package com.example.payments.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.math.BigDecimal;
import java.util.Set;

/** All fraud thresholds are configurable; defaults match the challenge spec. */
@ConfigurationProperties(prefix = "fraud")
public record FraudProperties(
        @DefaultValue("60") int velocityWindowSeconds,
        @DefaultValue("3") int velocityMaxTransactions,
        @DefaultValue("10000") BigDecimal highAmountThreshold,
        @DefaultValue("5000") BigDecimal highRiskAmountThreshold,
        @DefaultValue("30") int newUserAgeDays,
        @DefaultValue("5000") BigDecimal newUserAmountThreshold,
        @DefaultValue("GAMBLING,CRYPTO,ADULT") Set<String> highRiskCategories) {
}
