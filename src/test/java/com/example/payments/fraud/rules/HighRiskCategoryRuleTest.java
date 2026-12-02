package com.example.payments.fraud.rules;

import com.example.payments.config.FraudProperties;
import com.example.payments.domain.Decision;
import com.example.payments.fraud.FraudFixtures;
import com.example.payments.fraud.RuleResult;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class HighRiskCategoryRuleTest {

    private final HighRiskCategoryRule rule = new HighRiskCategoryRule(FraudFixtures.defaultProps());

    @Test
    void highRiskCategoryAboveThresholdDeclines() {
        RuleResult result = rule.evaluate(FraudFixtures.context("5000.01", "GAMBLING", 0, 365, "10000"));
        assertThat(result.triggered()).isTrue();
        assertThat(result.decision()).isEqualTo(Decision.DECLINED);
    }

    @Test
    void highRiskCategoryAtThresholdPasses() {
        assertThat(rule.evaluate(FraudFixtures.context("5000", "GAMBLING", 0, 365, "10000")).triggered()).isFalse();
    }

    @Test
    void safeCategoryWithHugeAmountPassesThisRule() {
        assertThat(rule.evaluate(FraudFixtures.context("99999", "RETAIL", 0, 365, "10000")).triggered()).isFalse();
    }

    @Test
    void categoryMatchingIsCaseInsensitive() {
        assertThat(rule.evaluate(FraudFixtures.context("6000", "crypto", 0, 365, "10000")).triggered()).isTrue();
    }

    @Test
    void highRiskSetIsConfigurable() {
        FraudProperties custom = new FraudProperties(60, 3,
                new BigDecimal("10000"), new BigDecimal("5000"),
                30, new BigDecimal("5000"), Set.of("WIRE_TRANSFER"));
        HighRiskCategoryRule customRule = new HighRiskCategoryRule(custom);
        assertThat(customRule.evaluate(FraudFixtures.context("6000", "WIRE_TRANSFER", 0, 365, "10000")).triggered()).isTrue();
        assertThat(customRule.evaluate(FraudFixtures.context("6000", "GAMBLING", 0, 365, "10000")).triggered()).isFalse();
    }

    @Test
    void codeIsStable() {
        assertThat(rule.code()).isEqualTo("HIGH_RISK_CATEGORY");
    }
}
