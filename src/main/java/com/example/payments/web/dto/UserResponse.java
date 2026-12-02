package com.example.payments.web.dto;

import com.example.payments.domain.KycStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record UserResponse(
        UUID id,
        String name,
        String email,
        KycStatus kycStatus,
        BigDecimal approvalLimit,
        Instant createdAt) {
}
