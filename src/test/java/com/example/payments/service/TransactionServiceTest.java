package com.example.payments.service;

import com.example.payments.domain.AuditLog;
import com.example.payments.domain.Decision;
import com.example.payments.domain.KycStatus;
import com.example.payments.domain.Transaction;
import com.example.payments.domain.User;
import com.example.payments.fraud.FraudDetectionService;
import com.example.payments.fraud.FraudEvaluation;
import com.example.payments.fraud.FraudFixtures;
import com.example.payments.fraud.TriggeredRule;
import com.example.payments.repository.AuditLogRepository;
import com.example.payments.repository.TransactionRepository;
import com.example.payments.repository.UserRepository;
import com.example.payments.service.exception.IdempotencyConflictException;
import com.example.payments.service.exception.TransactionNotFoundException;
import com.example.payments.service.exception.UserNotFoundException;
import com.example.payments.web.dto.TransactionRequest;
import com.example.payments.web.dto.TransactionResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TransactionServiceTest {

    @Mock
    private TransactionRepository transactionRepository;
    @Mock
    private AuditLogRepository auditLogRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private FraudDetectionService fraudDetectionService;
    @Mock
    private PlatformTransactionManager transactionManager;

    private TransactionService service() {
        return new TransactionService(transactionRepository, auditLogRepository, userRepository,
                fraudDetectionService, FraudFixtures.defaultProps(), new ObjectMapper(), transactionManager);
    }

    private User user() {
        return new User("Test", "test@example.com", KycStatus.VERIFIED,
                new BigDecimal("10000"), Instant.now().minus(Duration.ofDays(365)));
    }

    private TransactionRequest request(UUID userId) {
        return new TransactionRequest(userId, "m1", "RETAIL", new BigDecimal("100.00"));
    }

    private Transaction stored(UUID userId, String key, BigDecimal amount) {
        return new Transaction(userId, "m1", "RETAIL", amount, Decision.APPROVED, "[]", key, Instant.now());
    }

    // --- validation (explicit, no Bean Validation) ---

    @Test
    void nullUserIdIsRejected() {
        assertThatThrownBy(() -> service().process(new TransactionRequest(null, "m1", "RETAIL", BigDecimal.ONE), null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("userId");
    }

    @Test
    void blankMerchantIsRejected() {
        assertThatThrownBy(() -> service().process(new TransactionRequest(UUID.randomUUID(), " ", "RETAIL", BigDecimal.ONE), null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("merchantId");
    }

    @Test
    void blankCategoryIsRejected() {
        assertThatThrownBy(() -> service().process(new TransactionRequest(UUID.randomUUID(), "m1", "", BigDecimal.ONE), null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("category");
    }

    @Test
    void nullAmountIsRejected() {
        assertThatThrownBy(() -> service().process(new TransactionRequest(UUID.randomUUID(), "m1", "RETAIL", null), null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("amount");
    }

    @Test
    void zeroAmountIsRejected() {
        assertThatThrownBy(() -> service().process(new TransactionRequest(UUID.randomUUID(), "m1", "RETAIL", BigDecimal.ZERO), null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("positive");
    }

    @Test
    void negativeAmountIsRejected() {
        assertThatThrownBy(() -> service().process(new TransactionRequest(UUID.randomUUID(), "m1", "RETAIL", new BigDecimal("-5")), null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("positive");
    }

    @Test
    void threeDecimalAmountIsRejected() {
        assertThatThrownBy(() -> service().process(new TransactionRequest(UUID.randomUUID(), "m1", "RETAIL", new BigDecimal("1.234")), null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("decimal");
    }

    @Test
    void blankIdempotencyKeyIsRejected() {
        assertThatThrownBy(() -> service().process(request(UUID.randomUUID()), "   "))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Idempotency-Key");
    }

    @Test
    void overlongIdempotencyKeyIsRejected() {
        assertThatThrownBy(() -> service().process(request(UUID.randomUUID()), "x".repeat(201)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Idempotency-Key");
    }

    // --- processing ---

    @Test
    void unknownUserIsRejected() {
        UUID userId = UUID.randomUUID();
        when(userRepository.findByIdForUpdate(userId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service().process(request(userId), null))
                .isInstanceOf(UserNotFoundException.class);
    }

    @Test
    void approvedTransactionPersistsTransactionAndAuditTogether() {
        User user = user();
        when(userRepository.findByIdForUpdate(user.getId())).thenReturn(Optional.of(user));
        when(transactionRepository.countRecent(eq(user.getId()), any())).thenReturn(0L);
        when(fraudDetectionService.evaluate(any())).thenReturn(new FraudEvaluation(Decision.APPROVED, List.of()));

        TransactionResponse response = service().process(request(user.getId()), "key-1");

        assertThat(response.decision()).isEqualTo(Decision.APPROVED);
        assertThat(response.rulesTriggered()).isEmpty();

        ArgumentCaptor<Transaction> txCaptor = ArgumentCaptor.forClass(Transaction.class);
        verify(transactionRepository).save(txCaptor.capture());
        Transaction tx = txCaptor.getValue();
        assertThat(tx.getIdempotencyKey()).isEqualTo("key-1");
        assertThat(tx.getDecision()).isEqualTo(Decision.APPROVED);
        assertThat(tx.getRulesTriggered()).isEqualTo("[]");

        ArgumentCaptor<AuditLog> auditCaptor = ArgumentCaptor.forClass(AuditLog.class);
        verify(auditLogRepository).save(auditCaptor.capture());
        AuditLog audit = auditCaptor.getValue();
        assertThat(audit.getTransactionId()).isEqualTo(tx.getId());
        assertThat(audit.getDecision()).isEqualTo(Decision.APPROVED);
        assertThat(audit.getUserContext()).contains("VERIFIED");
    }

    @Test
    void declinedTransactionKeepsTriggeredRulesInAudit() {
        User user = user();
        when(userRepository.findByIdForUpdate(user.getId())).thenReturn(Optional.of(user));
        when(transactionRepository.countRecent(eq(user.getId()), any())).thenReturn(3L);
        TriggeredRule hit = new TriggeredRule("VELOCITY_LIMIT", Decision.DECLINED, "too many");
        when(fraudDetectionService.evaluate(any())).thenReturn(new FraudEvaluation(Decision.DECLINED, List.of(hit)));

        TransactionResponse response = service().process(request(user.getId()), null);

        assertThat(response.decision()).isEqualTo(Decision.DECLINED);
        assertThat(response.rulesTriggered()).extracting(TriggeredRule::code).containsExactly("VELOCITY_LIMIT");

        ArgumentCaptor<Transaction> txCaptor = ArgumentCaptor.forClass(Transaction.class);
        verify(transactionRepository).save(txCaptor.capture());
        assertThat(txCaptor.getValue().getRulesTriggered()).contains("VELOCITY_LIMIT");

        ArgumentCaptor<AuditLog> auditCaptor = ArgumentCaptor.forClass(AuditLog.class);
        verify(auditLogRepository).save(auditCaptor.capture());
        assertThat(auditCaptor.getValue().getDecision()).isEqualTo(Decision.DECLINED);
    }

    @Test
    void flaggedTransactionIsAllowedButRecorded() {
        User user = user();
        when(userRepository.findByIdForUpdate(user.getId())).thenReturn(Optional.of(user));
        when(transactionRepository.countRecent(eq(user.getId()), any())).thenReturn(0L);
        TriggeredRule hit = new TriggeredRule("NEW_USER_LARGE_AMOUNT", Decision.FLAGGED, "new account");
        when(fraudDetectionService.evaluate(any())).thenReturn(new FraudEvaluation(Decision.FLAGGED, List.of(hit)));

        TransactionResponse response = service().process(request(user.getId()), null);

        assertThat(response.decision()).isEqualTo(Decision.FLAGGED);
        verify(auditLogRepository).save(any(AuditLog.class));
    }

    // --- idempotency ---

    @Test
    void replayReturnsStoredResultWithoutProcessingAgain() {
        UUID userId = UUID.randomUUID();
        Transaction existing = stored(userId, "key-1", new BigDecimal("100.00"));
        when(transactionRepository.findByIdempotencyKey("key-1")).thenReturn(Optional.of(existing));

        TransactionResponse response = service().process(request(userId), "key-1");

        assertThat(response.transactionId()).isEqualTo(existing.getId());
        verify(userRepository, never()).findByIdForUpdate(any());
        verify(transactionRepository, never()).save(any());
        verify(auditLogRepository, never()).save(any());
    }

    @Test
    void replayToleratesEquivalentAmountScale() {
        UUID userId = UUID.randomUUID();
        Transaction existing = stored(userId, "key-1", new BigDecimal("100.00"));
        when(transactionRepository.findByIdempotencyKey("key-1")).thenReturn(Optional.of(existing));

        TransactionRequest equivalent = new TransactionRequest(userId, "m1", "RETAIL", new BigDecimal("100.0"));
        TransactionResponse response = service().process(equivalent, "key-1");

        assertThat(response.transactionId()).isEqualTo(existing.getId());
    }

    @Test
    void keyReusedWithDifferentPayloadConflicts() {
        UUID userId = UUID.randomUUID();
        Transaction existing = stored(userId, "key-1", new BigDecimal("100.00"));
        when(transactionRepository.findByIdempotencyKey("key-1")).thenReturn(Optional.of(existing));

        TransactionRequest different = new TransactionRequest(userId, "m1", "RETAIL", new BigDecimal("200.00"));
        assertThatThrownBy(() -> service().process(different, "key-1"))
                .isInstanceOf(IdempotencyConflictException.class);
    }

    @Test
    void concurrentSameKeyRaceReturnsTheWinnersResult() {
        UUID userId = UUID.randomUUID();
        Transaction winner = stored(userId, "key-1", new BigDecimal("100.00"));
        when(transactionRepository.findByIdempotencyKey("key-1"))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(winner));
        doThrow(new DataIntegrityViolationException("duplicate key value violates unique constraint"))
                .when(transactionManager).getTransaction(any());

        TransactionResponse response = service().process(request(userId), "key-1");

        assertThat(response.transactionId()).isEqualTo(winner.getId());
        verify(transactionRepository, never()).save(any());
    }

    // --- lookup ---

    @Test
    void getReturnsStoredTransactionWithRules() {
        UUID userId = UUID.randomUUID();
        Transaction tx = new Transaction(userId, "m1", "RETAIL", new BigDecimal("100.00"),
                Decision.DECLINED,
                "[{\"code\":\"VELOCITY_LIMIT\",\"decision\":\"DECLINED\",\"detail\":\"too many\"}]",
                null, Instant.now());
        when(transactionRepository.findById(tx.getId())).thenReturn(Optional.of(tx));

        TransactionResponse response = service().get(tx.getId());

        assertThat(response.decision()).isEqualTo(Decision.DECLINED);
        assertThat(response.rulesTriggered()).hasSize(1);
        assertThat(response.rulesTriggered().get(0).code()).isEqualTo("VELOCITY_LIMIT");
    }

    @Test
    void getUnknownTransactionThrows() {
        UUID id = UUID.randomUUID();
        when(transactionRepository.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service().get(id)).isInstanceOf(TransactionNotFoundException.class);
    }
}
