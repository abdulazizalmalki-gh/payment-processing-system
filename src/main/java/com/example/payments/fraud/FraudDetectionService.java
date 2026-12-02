package com.example.payments.fraud;

import com.example.payments.domain.Decision;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * Evaluates ALL rules (so the audit trail lists every rule that fired) and
 * aggregates: any DECLINED hit -> DECLINED, else any FLAGGED hit -> FLAGGED,
 * else APPROVED. Spring injects the rules ordered by their @Order annotation.
 */
@Service
public class FraudDetectionService {

    private static final Logger log = LoggerFactory.getLogger(FraudDetectionService.class);

    private final List<FraudRule> rules;

    public FraudDetectionService(List<FraudRule> rules) {
        this.rules = rules;
    }

    public FraudEvaluation evaluate(FraudContext context) {
        List<TriggeredRule> triggered = new ArrayList<>();
        for (FraudRule rule : rules) {
            RuleResult result = rule.evaluate(context);
            if (result.triggered()) {
                triggered.add(new TriggeredRule(rule.code(), result.decision(), result.detail()));
            }
        }
        Decision decision = aggregate(triggered);
        log.debug("fraud evaluation userId={} decision={} rulesTriggered={}",
                context.userId(), decision, triggered.size());
        return new FraudEvaluation(decision, List.copyOf(triggered));
    }

    private Decision aggregate(List<TriggeredRule> triggered) {
        if (triggered.stream().anyMatch(t -> t.decision() == Decision.DECLINED)) {
            return Decision.DECLINED;
        }
        if (triggered.stream().anyMatch(t -> t.decision() == Decision.FLAGGED)) {
            return Decision.FLAGGED;
        }
        return Decision.APPROVED;
    }
}
