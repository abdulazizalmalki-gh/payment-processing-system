package com.example.payments.fraud;

import com.example.payments.domain.Decision;

/** A rule that fired, recorded in the transaction and the audit trail. */
public record TriggeredRule(String code, Decision decision, String detail) {
}
