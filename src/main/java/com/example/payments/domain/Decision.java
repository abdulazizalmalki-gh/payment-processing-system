package com.example.payments.domain;

/** Outcome of fraud evaluation. DECLINED outranks FLAGGED outranks APPROVED. */
public enum Decision {
    APPROVED,
    FLAGGED,
    DECLINED
}
