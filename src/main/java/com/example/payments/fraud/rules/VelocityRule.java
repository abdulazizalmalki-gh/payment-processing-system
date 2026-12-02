package com.example.payments.fraud.rules;

import com.example.payments.config.FraudProperties;
import com.example.payments.domain.Decision;
import com.example.payments.fraud.FraudContext;
import com.example.payments.fraud.FraudRule;
import com.example.payments.fraud.RuleResult;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Rule 2: DECLINE if more than 3 transactions from the same user within
 * 60 seconds. Interpretation (documented in README): the count covers all
 * persisted attempts in the window EXCLUDING the current one; if that count
 * is already >= 3, the current transaction would be the 4th and is declined.
 * The count is computed under a pessimistic user-row lock, so concurrent
 * submissions cannot both slip through.
 */
@Component
@Order(2)
public class VelocityRule implements FraudRule {

    public static final String CODE = "VELOCITY_LIMIT";

    private final FraudProperties properties;

    public VelocityRule(FraudProperties properties) {
        this.properties = properties;
    }

    @Override
    public String code() {
        return CODE;
    }

    @Override
    public RuleResult evaluate(FraudContext context) {
        if (context.recentTransactionCount() >= properties.velocityMaxTransactions()) {
            return RuleResult.hit(Decision.DECLINED,
                    "user already has %d transactions in the last %d seconds (max %d)".formatted(
                            context.recentTransactionCount(),
                            properties.velocityWindowSeconds(),
                            properties.velocityMaxTransactions()));
        }
        return RuleResult.pass();
    }
}
