package com.example.payments.fraud;

import com.example.payments.domain.KycStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Everything a fraud rule may need, gathered ONCE by the service layer.
 * Rules are pure functions of this context: no repository access, no side
 * effects, trivially unit-testable.
 */
public record FraudContext(
        UUID userId,
        BigDecimal amount,
        String category,
        Instant userCreatedAt,
        BigDecimal approvalLimit,
        KycStatus kycStatus,
        long recentTransactionCount,
        Instant now) {
}
