package com.example.payments.service;

import com.example.payments.config.FraudProperties;
import com.example.payments.domain.AuditLog;
import com.example.payments.domain.Transaction;
import com.example.payments.domain.User;
import com.example.payments.fraud.FraudContext;
import com.example.payments.fraud.FraudDetectionService;
import com.example.payments.fraud.FraudEvaluation;
import com.example.payments.fraud.TriggeredRule;
import com.example.payments.repository.AuditLogRepository;
import com.example.payments.repository.TransactionRepository;
import com.example.payments.repository.UserRepository;
import com.example.payments.service.exception.IdempotencyConflictException;
import com.example.payments.service.exception.TransactionNotFoundException;
import com.example.payments.service.exception.UserNotFoundException;
import com.example.payments.web.dto.TransactionRequest;
import com.example.payments.web.dto.TransactionResponse;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Transaction processing.
 *
 * Concurrency: the user row is locked (SELECT ... FOR UPDATE) for the whole
 * evaluation + persist, so the velocity count and the insert are atomic per
 * user. Different users never block each other.
 *
 * Consistency: transaction row and audit row are written in ONE database
 * transaction — either both persist or neither does.
 *
 * Idempotency: an Idempotency-Key maps to a unique constraint. Replays return
 * the stored result; a concurrent same-key race is resolved by the constraint
 * (loser re-reads the winner's row). A key reused with a different payload is
 * a 409 conflict.
 */
@Service
public class TransactionService {

    private static final Logger log = LoggerFactory.getLogger(TransactionService.class);
    private static final int MAX_IDEMPOTENCY_KEY_LENGTH = 200;

    private final TransactionRepository transactionRepository;
    private final AuditLogRepository auditLogRepository;
    private final UserRepository userRepository;
    private final FraudDetectionService fraudDetectionService;
    private final FraudProperties properties;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;

    public TransactionService(TransactionRepository transactionRepository,
                              AuditLogRepository auditLogRepository,
                              UserRepository userRepository,
                              FraudDetectionService fraudDetectionService,
                              FraudProperties properties,
                              ObjectMapper objectMapper,
                              PlatformTransactionManager transactionManager) {
        this.transactionRepository = transactionRepository;
        this.auditLogRepository = auditLogRepository;
        this.userRepository = userRepository;
        this.fraudDetectionService = fraudDetectionService;
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.transactionTemplate.setTimeout(10);
    }

    public TransactionResponse process(TransactionRequest request, String idempotencyKey) {
        validate(request);
        String key = normalizeKey(idempotencyKey);

        if (key != null) {
            Optional<Transaction> existing = transactionRepository.findByIdempotencyKey(key);
            if (existing.isPresent()) {
                return replayOrConflict(existing.get(), request);
            }
        }

        try {
            return transactionTemplate.execute(status -> doProcess(request, key));
        } catch (DataIntegrityViolationException ex) {
            // Concurrent insert with the same idempotency key lost the unique-
            // constraint race: exactly one processing happened; return its result.
            if (key != null) {
                Optional<Transaction> winner = transactionRepository.findByIdempotencyKey(key);
                if (winner.isPresent()) {
                    return replayOrConflict(winner.get(), request);
                }
            }
            throw ex;
        }
    }

    @Transactional(readOnly = true)
    public TransactionResponse get(UUID id) {
        Transaction transaction = transactionRepository.findById(id)
                .orElseThrow(() -> new TransactionNotFoundException(id));
        return toResponse(transaction, parseRules(transaction.getRulesTriggered()));
    }

    private TransactionResponse doProcess(TransactionRequest request, String key) {
        User user = userRepository.findByIdForUpdate(request.userId())
                .orElseThrow(() -> new UserNotFoundException(request.userId()));

        Instant now = Instant.now();
        long recentCount = transactionRepository.countRecent(
                user.getId(), now.minusSeconds(properties.velocityWindowSeconds()));

        FraudContext context = new FraudContext(
                user.getId(), request.amount(), request.category().trim(),
                user.getCreatedAt(), user.getApprovalLimit(), user.getKycStatus(),
                recentCount, now);
        FraudEvaluation evaluation = fraudDetectionService.evaluate(context);

        Transaction transaction = new Transaction(
                user.getId(), request.merchantId().trim(), request.category().trim(),
                request.amount(), evaluation.decision(),
                toJson(evaluation.triggeredRules()), key, now);
        transactionRepository.save(transaction);

        long accountAgeDays = Duration.between(user.getCreatedAt(), now).toDays();
        String userContext = toJson(Map.of(
                "kycStatus", user.getKycStatus().name(),
                "accountAgeDays", accountAgeDays,
                "approvalLimit", user.getApprovalLimit()));
        auditLogRepository.save(new AuditLog(transaction, userContext));

        log.info("transaction processed id={} userId={} decision={} rulesTriggered={}",
                transaction.getId(), user.getId(), evaluation.decision(),
                evaluation.triggeredRules().size());
        return toResponse(transaction, evaluation.triggeredRules());
    }

    private TransactionResponse replayOrConflict(Transaction existing, TransactionRequest request) {
        if (!samePayload(existing, request)) {
            throw new IdempotencyConflictException();
        }
        log.info("idempotent replay transactionId={}", existing.getId());
        return toResponse(existing, parseRules(existing.getRulesTriggered()));
    }

    private boolean samePayload(Transaction transaction, TransactionRequest request) {
        return transaction.getUserId().equals(request.userId())
                && transaction.getMerchantId().equals(request.merchantId().trim())
                && transaction.getCategory().equals(request.category().trim())
                && transaction.getAmount().compareTo(request.amount()) == 0;
    }

    private void validate(TransactionRequest request) {
        if (request.userId() == null) {
            throw new IllegalArgumentException("userId must not be null");
        }
        if (request.merchantId() == null || request.merchantId().isBlank()) {
            throw new IllegalArgumentException("merchantId must not be blank");
        }
        if (request.category() == null || request.category().isBlank()) {
            throw new IllegalArgumentException("category must not be blank");
        }
        BigDecimal amount = request.amount();
        if (amount == null) {
            throw new IllegalArgumentException("amount must not be null");
        }
        if (amount.signum() <= 0) {
            throw new IllegalArgumentException("amount must be positive");
        }
        if (amount.scale() > 2) {
            throw new IllegalArgumentException("amount must have at most 2 decimal places");
        }
    }

    private String normalizeKey(String idempotencyKey) {
        if (idempotencyKey == null) {
            return null;
        }
        String key = idempotencyKey.trim();
        if (key.isEmpty()) {
            throw new IllegalArgumentException("Idempotency-Key must not be blank");
        }
        if (key.length() > MAX_IDEMPOTENCY_KEY_LENGTH) {
            throw new IllegalArgumentException("Idempotency-Key must be at most "
                    + MAX_IDEMPOTENCY_KEY_LENGTH + " characters");
        }
        return key;
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("failed to serialize audit payload", ex);
        }
    }

    private List<TriggeredRule> parseRules(String json) {
        try {
            return objectMapper.readValue(json, new TypeReference<List<TriggeredRule>>() { });
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("failed to read stored rules", ex);
        }
    }

    private TransactionResponse toResponse(Transaction transaction, List<TriggeredRule> rules) {
        return new TransactionResponse(
                transaction.getId(), transaction.getUserId(), transaction.getMerchantId(),
                transaction.getCategory(), transaction.getAmount(), transaction.getDecision(),
                rules, transaction.getCreatedAt());
    }
}
