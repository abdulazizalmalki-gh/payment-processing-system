package com.example.payments.web.dto;

import java.math.BigDecimal;
import java.util.UUID;

public record TransactionRequest(UUID userId, String merchantId, String category, BigDecimal amount) {
}
