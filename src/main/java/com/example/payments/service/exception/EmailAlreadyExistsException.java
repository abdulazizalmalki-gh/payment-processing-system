package com.example.payments.service.exception;

public class EmailAlreadyExistsException extends RuntimeException {

    public EmailAlreadyExistsException() {
        super("email already registered");
    }
}
