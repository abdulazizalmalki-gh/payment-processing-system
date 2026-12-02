package com.example.payments.web;

import com.example.payments.domain.Decision;
import com.example.payments.service.TransactionService;
import com.example.payments.service.exception.IdempotencyConflictException;
import com.example.payments.service.exception.TransactionNotFoundException;
import com.example.payments.service.exception.UserNotFoundException;
import com.example.payments.web.dto.TransactionRequest;
import com.example.payments.web.dto.TransactionResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(TransactionController.class)
class TransactionControllerTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private TransactionService transactionService;

    private final UUID userId = UUID.randomUUID();

    private TransactionResponse response(Decision decision) {
        return new TransactionResponse(UUID.randomUUID(), userId, "m1", "RETAIL",
                new BigDecimal("100.00"), decision, List.of(), Instant.parse("2026-01-15T12:00:00Z"));
    }

    private String body() throws Exception {
        return objectMapper.writeValueAsString(new TransactionRequest(userId, "m1", "RETAIL", new BigDecimal("100.00")));
    }

    @Test
    void approvedIsHttp200WithDecisionField() throws Exception {
        when(transactionService.process(any(), any())).thenReturn(response(Decision.APPROVED));

        mvc.perform(post("/api/v1/transactions").contentType(MediaType.APPLICATION_JSON).content(body()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.decision").value("APPROVED"))
                .andExpect(jsonPath("$.transactionId").exists());
    }

    @Test
    void declinedIsBusinessOutcomeNotHttpError() throws Exception {
        when(transactionService.process(any(), any())).thenReturn(response(Decision.DECLINED));

        mvc.perform(post("/api/v1/transactions").contentType(MediaType.APPLICATION_JSON).content(body()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.decision").value("DECLINED"));
    }

    @Test
    void flaggedIsHttp200() throws Exception {
        when(transactionService.process(any(), any())).thenReturn(response(Decision.FLAGGED));

        mvc.perform(post("/api/v1/transactions").contentType(MediaType.APPLICATION_JSON).content(body()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.decision").value("FLAGGED"));
    }

    @Test
    void validationErrorIs400ProblemDetail() throws Exception {
        when(transactionService.process(any(), any())).thenThrow(new IllegalArgumentException("amount must be positive"));

        mvc.perform(post("/api/v1/transactions").contentType(MediaType.APPLICATION_JSON).content(body()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid request"))
                .andExpect(jsonPath("$.detail").value("amount must be positive"));
    }

    @Test
    void unknownUserIs404() throws Exception {
        when(transactionService.process(any(), any())).thenThrow(new UserNotFoundException(userId));

        mvc.perform(post("/api/v1/transactions").contentType(MediaType.APPLICATION_JSON).content(body()))
                .andExpect(status().isNotFound());
    }

    @Test
    void idempotencyConflictIs409() throws Exception {
        when(transactionService.process(any(), any())).thenThrow(new IdempotencyConflictException());

        mvc.perform(post("/api/v1/transactions").contentType(MediaType.APPLICATION_JSON).content(body()))
                .andExpect(status().isConflict());
    }

    @Test
    void databaseDownFailsClosedWith503() throws Exception {
        when(transactionService.process(any(), any()))
                .thenThrow(new CannotGetJdbcConnectionException("db down", new SQLException("connection refused")));

        mvc.perform(post("/api/v1/transactions").contentType(MediaType.APPLICATION_JSON).content(body()))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.title").value("Service unavailable"));
    }

    @Test
    void queryTimeoutFailsClosedWith503() throws Exception {
        when(transactionService.process(any(), any())).thenThrow(new QueryTimeoutException("too slow"));

        mvc.perform(post("/api/v1/transactions").contentType(MediaType.APPLICATION_JSON).content(body()))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void unexpectedErrorIs500WithoutInternalDetails() throws Exception {
        when(transactionService.process(any(), any())).thenThrow(new RuntimeException("secret internal detail"));

        mvc.perform(post("/api/v1/transactions").contentType(MediaType.APPLICATION_JSON).content(body()))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.detail").value("An internal error occurred"));
    }

    @Test
    void malformedJsonIs400() throws Exception {
        mvc.perform(post("/api/v1/transactions").contentType(MediaType.APPLICATION_JSON).content("{invalid"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void invalidUuidInPathIs400() throws Exception {
        mvc.perform(get("/api/v1/transactions/not-a-uuid"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void getReturnsTransaction() throws Exception {
        TransactionResponse response = response(Decision.APPROVED);
        when(transactionService.get(response.transactionId())).thenReturn(response);

        mvc.perform(get("/api/v1/transactions/" + response.transactionId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionId").value(response.transactionId().toString()));
    }

    @Test
    void getUnknownTransactionIs404() throws Exception {
        UUID id = UUID.randomUUID();
        when(transactionService.get(id)).thenThrow(new TransactionNotFoundException(id));

        mvc.perform(get("/api/v1/transactions/" + id))
                .andExpect(status().isNotFound());
    }

    @Test
    void idempotencyHeaderIsForwardedToService() throws Exception {
        when(transactionService.process(any(), any())).thenReturn(response(Decision.APPROVED));

        mvc.perform(post("/api/v1/transactions").contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", "key-123").content(body()))
                .andExpect(status().isOk());

        verify(transactionService).process(any(), eq("key-123"));
    }
}
