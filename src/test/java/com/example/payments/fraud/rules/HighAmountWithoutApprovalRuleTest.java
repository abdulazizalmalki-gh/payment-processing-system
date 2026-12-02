package com.example.payments.fraud.rules;

import com.example.payments.domain.Decision;
import com.example.payments.fraud.FraudContext;
import com.example.payments.fraud.FraudFixtures;
import com.example.payments.fraud.RuleResult;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class HighAmountWithoutApprovalRuleTest {

    private final HighAmountWithoutApprovalRule rule =
            new HighAmountWithoutApprovalRule(FraudFixtures.defaultProps());

    @Test
    void amountExactlyAtThresholdPasses() {
        RuleResult result = rule.evaluate(FraudFixtures.context("10000", "RETAIL", 0, 365, "10000"));
        assertThat(result.triggered()).isFalse();
    }

    @Test
    void amountJustAboveThresholdWithoutApprovalDeclines() {
        RuleResult result = rule.evaluate(FraudFixtures.context("10000.01", "RETAIL", 0, 365, "10000"));
        assertThat(result.triggered()).isTrue();
        assertThat(result.decision()).isEqualTo(Decision.DECLINED);
    }

    @Test
    void amountAboveThresholdWithRaisedApprovalLimitPasses() {
        RuleResult result = rule.evaluate(FraudFixtures.context("20000", "RETAIL", 0, 365, "50000"));
        assertThat(result.triggered()).isFalse();
    }

    @Test
    void amountEqualToApprovalLimitPasses() {
        RuleResult result = rule.evaluate(FraudFixtures.context("20000", "RETAIL", 0, 365, "20000"));
        assertThat(result.triggered()).isFalse();
    }

    @Test
    void amountBelowThresholdPasses() {
        RuleResult result = rule.evaluate(FraudFixtures.context("9999.99", "RETAIL", 0, 365, "10000"));
        assertThat(result.triggered()).isFalse();
    }

    @Test
    void codeIsStable() {
        assertThat(rule.code()).isEqualTo("HIGH_AMOUNT_WITHOUT_APPROVAL");
    }
}
