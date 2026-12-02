package com.example.payments.fraud.rules;

import com.example.payments.domain.Decision;
import com.example.payments.fraud.FraudFixtures;
import com.example.payments.fraud.RuleResult;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class NewUserLargeAmountRuleTest {

    private final NewUserLargeAmountRule rule = new NewUserLargeAmountRule(FraudFixtures.defaultProps());

    @Test
    void newUserAboveThresholdIsFlaggedNotDeclined() {
        RuleResult result = rule.evaluate(FraudFixtures.context("5000.01", "RETAIL", 0, 29, "10000"));
        assertThat(result.triggered()).isTrue();
        assertThat(result.decision()).isEqualTo(Decision.FLAGGED);
    }

    @Test
    void newUserAtThresholdPasses() {
        assertThat(rule.evaluate(FraudFixtures.context("5000", "RETAIL", 0, 0, "10000")).triggered()).isFalse();
    }

    @Test
    void accountExactly30DaysOldPasses() {
        assertThat(rule.evaluate(FraudFixtures.context("9000", "RETAIL", 0, 30, "10000")).triggered()).isFalse();
    }

    @Test
    void oldUserLargeAmountPasses() {
        assertThat(rule.evaluate(FraudFixtures.context("9000", "RETAIL", 0, 365, "10000")).triggered()).isFalse();
    }

    @Test
    void codeIsStable() {
        assertThat(rule.code()).isEqualTo("NEW_USER_LARGE_AMOUNT");
    }
}
