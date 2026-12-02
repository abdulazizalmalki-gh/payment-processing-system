package com.example.payments.fraud;

import com.example.payments.domain.Decision;
import com.example.payments.fraud.rules.HighAmountWithoutApprovalRule;
import com.example.payments.fraud.rules.HighRiskCategoryRule;
import com.example.payments.fraud.rules.NewUserLargeAmountRule;
import com.example.payments.fraud.rules.VelocityRule;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FraudDetectionServiceTest {

    private final FraudDetectionService service = new FraudDetectionService(List.of(
            new HighAmountWithoutApprovalRule(FraudFixtures.defaultProps()),
            new VelocityRule(FraudFixtures.defaultProps()),
            new HighRiskCategoryRule(FraudFixtures.defaultProps()),
            new NewUserLargeAmountRule(FraudFixtures.defaultProps())));

    @Test
    void cleanTransactionIsApproved() {
        FraudEvaluation evaluation = service.evaluate(FraudFixtures.context("100", "RETAIL", 0, 365, "10000"));
        assertThat(evaluation.decision()).isEqualTo(Decision.APPROVED);
        assertThat(evaluation.triggeredRules()).isEmpty();
    }

    @Test
    void declineOutranksFlag() {
        // new user (would FLAG) + high-risk category above threshold (DECLINE)
        FraudEvaluation evaluation = service.evaluate(FraudFixtures.context("6000", "GAMBLING", 0, 1, "10000"));
        assertThat(evaluation.decision()).isEqualTo(Decision.DECLINED);
        assertThat(evaluation.triggeredRules()).extracting(TriggeredRule::code)
                .containsExactly("HIGH_RISK_CATEGORY", "NEW_USER_LARGE_AMOUNT");
    }

    @Test
    void flagOnlyOutcomeIsFlagged() {
        FraudEvaluation evaluation = service.evaluate(FraudFixtures.context("6000", "RETAIL", 0, 1, "10000"));
        assertThat(evaluation.decision()).isEqualTo(Decision.FLAGGED);
        assertThat(evaluation.triggeredRules()).hasSize(1);
        assertThat(evaluation.triggeredRules().get(0).code()).isEqualTo("NEW_USER_LARGE_AMOUNT");
    }

    @Test
    void allTriggeredRulesAreCollectedForAudit() {
        // hits all four rules at once
        FraudEvaluation evaluation = service.evaluate(FraudFixtures.context("20000", "GAMBLING", 3, 1, "10000"));
        assertThat(evaluation.decision()).isEqualTo(Decision.DECLINED);
        assertThat(evaluation.triggeredRules()).extracting(TriggeredRule::code).containsExactly(
                "HIGH_AMOUNT_WITHOUT_APPROVAL", "VELOCITY_LIMIT", "HIGH_RISK_CATEGORY", "NEW_USER_LARGE_AMOUNT");
    }

    @Test
    void emptyRuleListApproves() {
        FraudEvaluation evaluation = new FraudDetectionService(List.of())
                .evaluate(FraudFixtures.context("100", "RETAIL", 0, 365, "10000"));
        assertThat(evaluation.decision()).isEqualTo(Decision.APPROVED);
    }

    @Test
    void everyRuleIsEvaluatedEvenAfterADeclineHit() {
        FraudRule first = mock(FraudRule.class);
        FraudRule second = mock(FraudRule.class);
        when(first.code()).thenReturn("FIRST");
        when(first.evaluate(any())).thenReturn(RuleResult.hit(Decision.DECLINED, "no"));
        when(second.evaluate(any())).thenReturn(RuleResult.pass());

        FraudEvaluation evaluation = new FraudDetectionService(List.of(first, second))
                .evaluate(FraudFixtures.context("100", "RETAIL", 0, 365, "10000"));

        assertThat(evaluation.decision()).isEqualTo(Decision.DECLINED);
        verify(second).evaluate(any()); // no short-circuit: audit must see every rule
    }
}
