package com.example.payments.service.exception;

import java.util.UUID;

public class TransactionNotFoundException extends RuntimeException {

    public TransactionNotFoundException(UUID id) {
        super("transaction not found: " + id);
    }
}
