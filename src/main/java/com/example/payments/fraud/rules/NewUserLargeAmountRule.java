package com.example.payments.fraud.rules;

import com.example.payments.config.FraudProperties;
import com.example.payments.domain.Decision;
import com.example.payments.fraud.FraudContext;
import com.example.payments.fraud.FraudRule;
import com.example.payments.fraud.RuleResult;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Rule 4: FLAG (but allow) if amount > 5,000 from a user whose account was
 * created less than 30 days ago. FLAGGED transactions are processed and
 * count toward the velocity window like any other persisted attempt.
 */
@Component
@Order(4)
public class NewUserLargeAmountRule implements FraudRule {

    public static final String CODE = "NEW_USER_LARGE_AMOUNT";

    private final FraudProperties properties;

    public NewUserLargeAmountRule(FraudProperties properties) {
        this.properties = properties;
    }

    @Override
    public String code() {
        return CODE;
    }

    @Override
    public RuleResult evaluate(FraudContext context) {
        long accountAgeDays = Duration.between(context.userCreatedAt(), context.now()).toDays();
        boolean isNewUser = accountAgeDays < properties.newUserAgeDays();
        boolean aboveThreshold = context.amount().compareTo(properties.newUserAmountThreshold()) > 0;
        if (isNewUser && aboveThreshold) {
            return RuleResult.hit(Decision.FLAGGED,
                    "account age %d days is below %d and amount %s exceeds %s".formatted(
                            accountAgeDays, properties.newUserAgeDays(),
                            context.amount(), properties.newUserAmountThreshold()));
        }
        return RuleResult.pass();
    }
}
