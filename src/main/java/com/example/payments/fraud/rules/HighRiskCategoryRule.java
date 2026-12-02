package com.example.payments.fraud.rules;

import com.example.payments.config.FraudProperties;
import com.example.payments.domain.Decision;
import com.example.payments.fraud.FraudContext;
import com.example.payments.fraud.FraudRule;
import com.example.payments.fraud.RuleResult;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * Rule 3: DECLINE if the category is high-risk AND amount > 5,000.
 * The high-risk set is configurable (fraud.high-risk-categories).
 */
@Component
@Order(3)
public class HighRiskCategoryRule implements FraudRule {

    public static final String CODE = "HIGH_RISK_CATEGORY";

    private final FraudProperties properties;

    public HighRiskCategoryRule(FraudProperties properties) {
        this.properties = properties;
    }

    @Override
    public String code() {
        return CODE;
    }

    @Override
    public RuleResult evaluate(FraudContext context) {
        boolean highRisk = properties.highRiskCategories().contains(
                context.category().toUpperCase(Locale.ROOT));
        boolean aboveThreshold = context.amount().compareTo(properties.highRiskAmountThreshold()) > 0;
        if (highRisk && aboveThreshold) {
            return RuleResult.hit(Decision.DECLINED,
                    "category %s is high-risk and amount %s exceeds %s".formatted(
                            context.category(), context.amount(), properties.highRiskAmountThreshold()));
        }
        return RuleResult.pass();
    }
}
