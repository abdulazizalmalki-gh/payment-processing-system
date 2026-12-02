package com.example.payments.integration;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** User management endpoints and the approval-limit flow end to end. */
class UserManagementIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void createQueryUpdateAndRaisedApprovalAllowsHighAmount() {
        ResponseEntity<JsonNode> created = rest.postForEntity("/api/v1/users",
                Map.of("name", "Approval User", "email", "approval@example.com"), JsonNode.class);
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        UUID userId = UUID.fromString(created.getBody().get("id").asText());
        assertThat(created.getBody().get("kycStatus").asText()).isEqualTo("PENDING");
        assertThat(created.getBody().get("approvalLimit").decimalValue()).isEqualByComparingTo("10000");

        ResponseEntity<JsonNode> fetched = rest.getForEntity("/api/v1/users/" + userId, JsonNode.class);
        assertThat(fetched.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(fetched.getBody().get("email").asText()).isEqualTo("approval@example.com");

        HttpHeaders headers = new HttpHeaders();
        headers.set("Content-Type", "application/json");
        ResponseEntity<JsonNode> patched = rest.exchange("/api/v1/users/" + userId, HttpMethod.PATCH,
                new HttpEntity<>(Map.of("kycStatus", "VERIFIED", "approvalLimit", new BigDecimal("50000")), headers),
                JsonNode.class);
        assertThat(patched.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(patched.getBody().get("kycStatus").asText()).isEqualTo("VERIFIED");

        // with the raised approval limit, rule 1 no longer fires — but the brand-new
        // account still trips rule 4, so the outcome is FLAGGED (allowed), not DECLINED
        ResponseEntity<JsonNode> flagged = rest.postForEntity("/api/v1/transactions",
                Map.of("userId", userId, "merchantId", "m1", "category", "RETAIL",
                        "amount", new BigDecimal("20000")), JsonNode.class);
        assertThat(flagged.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(flagged.getBody().get("decision").asText()).isEqualTo("FLAGGED");
        assertThat(flagged.getBody().get("rulesTriggered")).hasSize(1);
        assertThat(flagged.getBody().get("rulesTriggered").get(0).get("code").asText())
                .isEqualTo("NEW_USER_LARGE_AMOUNT");

        // age the account past 30 days: the same high amount is now fully APPROVED
        jdbcTemplate.update("update users set created_at = now() - interval '31 days' where id = ?", userId);
        ResponseEntity<JsonNode> transaction = rest.postForEntity("/api/v1/transactions",
                Map.of("userId", userId, "merchantId", "m1", "category", "RETAIL",
                        "amount", new BigDecimal("20000")), JsonNode.class);
        assertThat(transaction.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(transaction.getBody().get("decision").asText()).isEqualTo("APPROVED");
    }

    @Test
    void duplicateEmailIs409() {
        rest.postForEntity("/api/v1/users",
                Map.of("name", "Dup One", "email", "duplicate@example.com"), JsonNode.class);
        ResponseEntity<JsonNode> second = rest.postForEntity("/api/v1/users",
                Map.of("name", "Dup Two", "email", "duplicate@example.com"), JsonNode.class);
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void unknownUserIs404() {
        ResponseEntity<JsonNode> response = rest.getForEntity("/api/v1/users/" + UUID.randomUUID(), JsonNode.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void invalidKycOnPatchIs400() {
        ResponseEntity<JsonNode> created = rest.postForEntity("/api/v1/users",
                Map.of("name", "Bad Kyc", "email", "badkyc@example.com"), JsonNode.class);
        UUID userId = UUID.fromString(created.getBody().get("id").asText());

        HttpHeaders headers = new HttpHeaders();
        headers.set("Content-Type", "application/json");
        ResponseEntity<JsonNode> patched = rest.exchange("/api/v1/users/" + userId, HttpMethod.PATCH,
                new HttpEntity<>(Map.of("kycStatus", "GOLD"), headers), JsonNode.class);
        assertThat(patched.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }
}
