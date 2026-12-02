package com.example.payments.integration;

import com.example.payments.domain.Decision;
import com.example.payments.repository.AuditLogRepository;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** End-to-end flows against a real PostgreSQL (Testcontainers). */
class PaymentFlowIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private AuditLogRepository auditLogRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UUID createUser(String email) {
        ResponseEntity<JsonNode> response = rest.postForEntity("/api/v1/users",
                Map.of("name", "Flow User", "email", email), JsonNode.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return UUID.fromString(response.getBody().get("id").asText());
    }

    private ResponseEntity<JsonNode> postTransaction(UUID userId, String amount, String category) {
        return rest.postForEntity("/api/v1/transactions",
                Map.of("userId", userId, "merchantId", "m1", "category", category,
                        "amount", new BigDecimal(amount)), JsonNode.class);
    }

    @Test
    void approvedTransactionAndAuditArePersistedTogether() {
        UUID userId = createUser("flow-approved@example.com");

        ResponseEntity<JsonNode> response = postTransaction(userId, "100.00", "RETAIL");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().get("decision").asText()).isEqualTo("APPROVED");
        assertThat(response.getBody().get("rulesTriggered")).isEmpty();
        UUID transactionId = UUID.fromString(response.getBody().get("transactionId").asText());

        // readable through the API
        ResponseEntity<JsonNode> fetched = rest.getForEntity("/api/v1/transactions/" + transactionId, JsonNode.class);
        assertThat(fetched.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(fetched.getBody().get("decision").asText()).isEqualTo("APPROVED");

        // audit row exists with the user context snapshot
        var audit = auditLogRepository.findByTransactionId(transactionId).orElseThrow();
        assertThat(audit.getDecision()).isEqualTo(Decision.APPROVED);
        assertThat(audit.getUserContext()).contains("kycStatus");

        // durable: visible over a fresh JDBC connection after commit
        Integer auditCount = jdbcTemplate.queryForObject(
                "select count(*) from audit_logs where transaction_id = ?", Integer.class, transactionId);
        assertThat(auditCount).isEqualTo(1);
    }

    @Test
    void highAmountWithoutApprovalIsDeclinedAndAudited() {
        UUID userId = createUser("flow-highamount@example.com");

        ResponseEntity<JsonNode> response = postTransaction(userId, "20000", "RETAIL");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().get("decision").asText()).isEqualTo("DECLINED");
        assertThat(response.getBody().get("rulesTriggered").get(0).get("code").asText())
                .isEqualTo("HIGH_AMOUNT_WITHOUT_APPROVAL");

        UUID transactionId = UUID.fromString(response.getBody().get("transactionId").asText());
        var audit = auditLogRepository.findByTransactionId(transactionId).orElseThrow();
        assertThat(audit.getDecision()).isEqualTo(Decision.DECLINED);
        assertThat(audit.getRulesTriggered()).contains("HIGH_AMOUNT_WITHOUT_APPROVAL");
    }

    @Test
    void highRiskCategoryAboveThresholdIsDeclined() {
        UUID userId = createUser("flow-highrisk@example.com");

        ResponseEntity<JsonNode> response = postTransaction(userId, "6000", "GAMBLING");

        assertThat(response.getBody().get("decision").asText()).isEqualTo("DECLINED");
        assertThat(response.getBody().get("rulesTriggered").get(0).get("code").asText())
                .isEqualTo("HIGH_RISK_CATEGORY");
    }

    @Test
    void newUserLargeAmountIsFlaggedButAllowed() {
        UUID userId = createUser("flow-newuser@example.com");

        ResponseEntity<JsonNode> response = postTransaction(userId, "6000", "RETAIL");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().get("decision").asText()).isEqualTo("FLAGGED");
        assertThat(response.getBody().get("rulesTriggered").get(0).get("code").asText())
                .isEqualTo("NEW_USER_LARGE_AMOUNT");
    }

    @Test
    void fourthTransactionWithinTheWindowIsDeclined() {
        UUID userId = createUser("flow-velocity@example.com");

        for (int i = 0; i < 3; i++) {
            assertThat(postTransaction(userId, "10.00", "RETAIL").getBody().get("decision").asText())
                    .isEqualTo("APPROVED");
        }
        ResponseEntity<JsonNode> fourth = postTransaction(userId, "10.00", "RETAIL");
        assertThat(fourth.getBody().get("decision").asText()).isEqualTo("DECLINED");
        assertThat(fourth.getBody().get("rulesTriggered").get(0).get("code").asText())
                .isEqualTo("VELOCITY_LIMIT");
    }

    @Test
    void unknownUserIs404() {
        ResponseEntity<JsonNode> response = postTransaction(UUID.randomUUID(), "10.00", "RETAIL");
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void negativeAmountIs400() {
        UUID userId = createUser("flow-negative@example.com");
        ResponseEntity<JsonNode> response = postTransaction(userId, "-5", "RETAIL");
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void corruptStoredRulesSurfaceAs500WithoutLeakingInternals() {
        UUID userId = createUser("flow-corrupt@example.com");
        UUID transactionId = UUID.randomUUID();
        jdbcTemplate.update(
                "insert into transactions (id, user_id, merchant_id, category, amount, decision, rules_triggered, created_at) "
                        + "values (?, ?, ?, ?, ?, ?, ?::jsonb, now())",
                transactionId, userId, "m1", "RETAIL", new BigDecimal("10.00"), "APPROVED",
                "{\"unexpected\":true}");

        ResponseEntity<JsonNode> response = rest.getForEntity("/api/v1/transactions/" + transactionId, JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getBody().get("detail").asText()).isEqualTo("An internal error occurred");
    }
}
