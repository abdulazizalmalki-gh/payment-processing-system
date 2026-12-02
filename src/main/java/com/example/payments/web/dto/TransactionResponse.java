package com.example.payments.web.dto;

import com.example.payments.domain.Decision;
import com.example.payments.fraud.TriggeredRule;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Processing result. APPROVED / FLAGGED / DECLINED are business outcomes and
 * are returned with HTTP 200; transport/validation errors use ProblemDetail.
 */
public record TransactionResponse(
        UUID transactionId,
        UUID userId,
        String merchantId,
        String category,
        BigDecimal amount,
        Decision decision,
        List<TriggeredRule> rulesTriggered,
        Instant timestamp) {
}
