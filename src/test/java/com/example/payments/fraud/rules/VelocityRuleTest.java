package com.example.payments.fraud.rules;

import com.example.payments.config.FraudProperties;
import com.example.payments.domain.Decision;
import com.example.payments.fraud.FraudFixtures;
import com.example.payments.fraud.RuleResult;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class VelocityRuleTest {

    private final VelocityRule rule = new VelocityRule(FraudFixtures.defaultProps());

    @Test
    void zeroRecentTransactionsPasses() {
        assertThat(rule.evaluate(FraudFixtures.context("10", "RETAIL", 0, 365, "10000")).triggered()).isFalse();
    }

    @Test
    void twoRecentTransactionsPasses() {
        assertThat(rule.evaluate(FraudFixtures.context("10", "RETAIL", 2, 365, "10000")).triggered()).isFalse();
    }

    @Test
    void threeRecentTransactionsDeclinesTheFourth() {
        RuleResult result = rule.evaluate(FraudFixtures.context("10", "RETAIL", 3, 365, "10000"));
        assertThat(result.triggered()).isTrue();
        assertThat(result.decision()).isEqualTo(Decision.DECLINED);
    }

    @Test
    void thresholdIsConfigurable() {
        FraudProperties custom = new FraudProperties(60, 5,
                new BigDecimal("10000"), new BigDecimal("5000"),
                30, new BigDecimal("5000"), Set.of("GAMBLING"));
        VelocityRule customRule = new VelocityRule(custom);
        assertThat(customRule.evaluate(FraudFixtures.context("10", "RETAIL", 4, 365, "10000")).triggered()).isFalse();
        assertThat(customRule.evaluate(FraudFixtures.context("10", "RETAIL", 5, 365, "10000")).triggered()).isTrue();
    }

    @Test
    void codeIsStable() {
        assertThat(rule.code()).isEqualTo("VELOCITY_LIMIT");
    }
}
