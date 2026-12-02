package com.example.payments.web.dto;

import java.math.BigDecimal;

/** User creation payload. kycStatus and approvalLimit are optional (defaults: PENDING, 10000). */
public record CreateUserRequest(String name, String email, String kycStatus, BigDecimal approvalLimit) {
}
