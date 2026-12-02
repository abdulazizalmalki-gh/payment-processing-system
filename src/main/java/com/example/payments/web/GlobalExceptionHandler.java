package com.example.payments.web;

import com.example.payments.service.exception.EmailAlreadyExistsException;
import com.example.payments.service.exception.IdempotencyConflictException;
import com.example.payments.service.exception.TransactionNotFoundException;
import com.example.payments.service.exception.UserNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.time.Instant;

/**
 * Maps exceptions to RFC 7807 ProblemDetail responses.
 *
 * Resilience policy is FAIL-CLOSED: when the database is slow or unavailable
 * we return 503 and accept nothing we cannot durably record — a bank never
 * approves blind. Clients can retry safely (idempotency keys).
 *
 * No stack traces, filesystem paths or internal identifiers leak to clients.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail invalidRequest(IllegalArgumentException ex) {
        return problem(HttpStatus.BAD_REQUEST, "Invalid request", ex.getMessage());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ProblemDetail malformedBody(HttpMessageNotReadableException ex) {
        return problem(HttpStatus.BAD_REQUEST, "Invalid request", "Malformed request body");
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ProblemDetail typeMismatch(MethodArgumentTypeMismatchException ex) {
        return problem(HttpStatus.BAD_REQUEST, "Invalid request",
                "Invalid value for parameter '" + ex.getName() + "'");
    }

    @ExceptionHandler(UserNotFoundException.class)
    public ProblemDetail userNotFound(UserNotFoundException ex) {
        return problem(HttpStatus.NOT_FOUND, "Not found", "User not found");
    }

    @ExceptionHandler(TransactionNotFoundException.class)
    public ProblemDetail transactionNotFound(TransactionNotFoundException ex) {
        return problem(HttpStatus.NOT_FOUND, "Not found", "Transaction not found");
    }

    @ExceptionHandler(EmailAlreadyExistsException.class)
    public ProblemDetail emailExists(EmailAlreadyExistsException ex) {
        return problem(HttpStatus.CONFLICT, "Conflict", "Email already registered");
    }

    @ExceptionHandler(IdempotencyConflictException.class)
    public ProblemDetail idempotencyConflict(IdempotencyConflictException ex) {
        return problem(HttpStatus.CONFLICT, "Conflict",
                "Idempotency key was already used with a different payload");
    }

    @ExceptionHandler({
            CannotGetJdbcConnectionException.class,
            DataAccessResourceFailureException.class,
            QueryTimeoutException.class,
            TransactionSystemException.class,
            ConcurrencyFailureException.class})
    public ProblemDetail databaseUnavailable(Exception ex) {
        log.warn("database unavailable or too slow, failing closed: {}", ex.getClass().getSimpleName());
        return problem(HttpStatus.SERVICE_UNAVAILABLE, "Service unavailable",
                "Service temporarily unavailable, please retry");
    }

    @ExceptionHandler(Exception.class)
    public ProblemDetail unexpected(Exception ex) {
        log.error("unhandled exception", ex);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "Internal error", "An internal error occurred");
    }

    private ProblemDetail problem(HttpStatus status, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        problem.setProperty("timestamp", Instant.now());
        return problem;
    }
}
