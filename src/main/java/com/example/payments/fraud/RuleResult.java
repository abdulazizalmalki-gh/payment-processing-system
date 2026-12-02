package com.example.payments.fraud;

import com.example.payments.domain.Decision;

/** Outcome of a single rule: either a pass, or a hit with a severity and detail. */
public record RuleResult(boolean triggered, Decision decision, String detail) {

    public static RuleResult pass() {
        return new RuleResult(false, null, null);
    }

    public static RuleResult hit(Decision decision, String detail) {
        return new RuleResult(true, decision, detail);
    }
}
