package com.example.payments.fraud.rules;

import com.example.payments.config.FraudProperties;
import com.example.payments.domain.Decision;
import com.example.payments.fraud.FraudContext;
import com.example.payments.fraud.FraudRule;
import com.example.payments.fraud.RuleResult;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Rule 1: DECLINE if amount > 10,000 without prior user approval.
 * "Prior approval" is modelled as the user's approval limit (default 10,000,
 * raisable via the user update endpoint). An amount above the threshold is
 * declined unless the user's limit covers it.
 */
@Component
@Order(1)
public class HighAmountWithoutApprovalRule implements FraudRule {

    public static final String CODE = "HIGH_AMOUNT_WITHOUT_APPROVAL";

    private final FraudProperties properties;

    public HighAmountWithoutApprovalRule(FraudProperties properties) {
        this.properties = properties;
    }

    @Override
    public String code() {
        return CODE;
    }

    @Override
    public RuleResult evaluate(FraudContext context) {
        boolean aboveThreshold = context.amount().compareTo(properties.highAmountThreshold()) > 0;
        boolean aboveApproval = context.amount().compareTo(context.approvalLimit()) > 0;
        if (aboveThreshold && aboveApproval) {
            return RuleResult.hit(Decision.DECLINED,
                    "amount %s exceeds %s and the user's approval limit %s".formatted(
                            context.amount(), properties.highAmountThreshold(), context.approvalLimit()));
        }
        return RuleResult.pass();
    }
}
