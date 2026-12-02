package com.example.payments.fraud;

import com.example.payments.domain.Decision;

import java.util.List;

/** Aggregate outcome: final decision plus every rule that fired. */
public record FraudEvaluation(Decision decision, List<TriggeredRule> triggeredRules) {
}
