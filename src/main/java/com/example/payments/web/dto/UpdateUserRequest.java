package com.example.payments.web.dto;

import java.math.BigDecimal;

/** Partial user update. Null fields are left unchanged. */
public record UpdateUserRequest(String name, String kycStatus, BigDecimal approvalLimit) {
}
