package com.example.payments.fraud;

/**
 * Strategy interface: one implementation per fraud rule. Rules are pure
 * functions of {@link FraudContext}; adding a rule means adding a class,
 * never editing existing ones (open/closed principle).
 */
public interface FraudRule {

    /** Stable identifier recorded in the audit trail. */
    String code();

    RuleResult evaluate(FraudContext context);
}
