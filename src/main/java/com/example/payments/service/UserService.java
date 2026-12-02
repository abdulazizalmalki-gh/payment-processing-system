package com.example.payments.service;

import com.example.payments.domain.KycStatus;
import com.example.payments.domain.User;
import com.example.payments.repository.UserRepository;
import com.example.payments.service.exception.EmailAlreadyExistsException;
import com.example.payments.service.exception.UserNotFoundException;
import com.example.payments.web.dto.CreateUserRequest;
import com.example.payments.web.dto.UpdateUserRequest;
import com.example.payments.web.dto.UserResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * User management. Validation is explicit (no Bean Validation annotations):
 * every constraint is spelled out here and covered by a test.
 */
@Service
public class UserService {

    private static final Logger log = LoggerFactory.getLogger(UserService.class);
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    private static final BigDecimal DEFAULT_APPROVAL_LIMIT = new BigDecimal("10000");

    private final UserRepository userRepository;

    public UserService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Transactional
    public UserResponse create(CreateUserRequest request) {
        String name = requireText(request.name(), "name");
        String email = requireText(request.email(), "email").toLowerCase(Locale.ROOT);
        if (!EMAIL_PATTERN.matcher(email).matches()) {
            throw new IllegalArgumentException("email must be a valid email address");
        }
        if (userRepository.findByEmail(email).isPresent()) {
            throw new EmailAlreadyExistsException();
        }
        BigDecimal approvalLimit = request.approvalLimit() == null
                ? DEFAULT_APPROVAL_LIMIT
                : validateLimit(request.approvalLimit());
        KycStatus kycStatus = parseKyc(request.kycStatus(), KycStatus.PENDING);

        User user = new User(name, email, kycStatus, approvalLimit, Instant.now());
        userRepository.save(user);
        log.info("user created id={} kycStatus={} approvalLimit={}", user.getId(), kycStatus, approvalLimit);
        return toResponse(user);
    }

    @Transactional(readOnly = true)
    public UserResponse get(UUID id) {
        return toResponse(findUser(id));
    }

    @Transactional
    public UserResponse update(UUID id, UpdateUserRequest request) {
        User user = findUser(id);
        if (request.name() != null) {
            user.setName(requireText(request.name(), "name"));
        }
        if (request.kycStatus() != null) {
            user.setKycStatus(parseKyc(request.kycStatus(), null));
        }
        if (request.approvalLimit() != null) {
            user.setApprovalLimit(validateLimit(request.approvalLimit()));
        }
        userRepository.save(user);
        log.info("user updated id={} kycStatus={} approvalLimit={}",
                user.getId(), user.getKycStatus(), user.getApprovalLimit());
        return toResponse(user);
    }

    private User findUser(UUID id) {
        return userRepository.findById(id).orElseThrow(() -> new UserNotFoundException(id));
    }

    private KycStatus parseKyc(String value, KycStatus defaultValue) {
        if (value == null || value.isBlank()) {
            if (defaultValue == null) {
                throw new IllegalArgumentException("kycStatus must be one of PENDING, VERIFIED, REJECTED");
            }
            return defaultValue;
        }
        try {
            return KycStatus.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("kycStatus must be one of PENDING, VERIFIED, REJECTED");
        }
    }

    private BigDecimal validateLimit(BigDecimal limit) {
        if (limit.signum() < 0) {
            throw new IllegalArgumentException("approvalLimit must not be negative");
        }
        if (limit.scale() > 2) {
            throw new IllegalArgumentException("approvalLimit must have at most 2 decimal places");
        }
        return limit;
    }

    private String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value.trim();
    }

    private UserResponse toResponse(User user) {
        return new UserResponse(user.getId(), user.getName(), user.getEmail(),
                user.getKycStatus(), user.getApprovalLimit(), user.getCreatedAt());
    }
}
