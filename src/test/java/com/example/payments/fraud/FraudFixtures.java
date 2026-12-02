package com.example.payments.fraud;

import com.example.payments.config.FraudProperties;
import com.example.payments.domain.KycStatus;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/** Shared fixtures for fraud unit tests. */
public final class FraudFixtures {

    public static final Instant NOW = Instant.parse("2026-01-15T12:00:00Z");

    private FraudFixtures() {
    }

    public static FraudProperties defaultProps() {
        return new FraudProperties(60, 3,
                new BigDecimal("10000"), new BigDecimal("5000"),
                30, new BigDecimal("5000"),
                Set.of("GAMBLING", "CRYPTO", "ADULT"));
    }

    public static FraudContext context(String amount, String category, long recentCount,
                                       long accountAgeDays, String approvalLimit) {
        return new FraudContext(
                UUID.randomUUID(),
                new BigDecimal(amount),
                category,
                NOW.minus(Duration.ofDays(accountAgeDays)),
                new BigDecimal(approvalLimit),
                KycStatus.VERIFIED,
                recentCount,
                NOW);
    }
}
