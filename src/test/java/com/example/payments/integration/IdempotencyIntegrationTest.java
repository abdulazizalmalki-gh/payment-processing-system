package com.example.payments.integration;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** Idempotency keys: replays are safe, races process exactly once. */
class IdempotencyIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UUID createUser(String email) {
        ResponseEntity<JsonNode> response = rest.postForEntity("/api/v1/users",
                Map.of("name", "Idempotency User", "email", email), JsonNode.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return UUID.fromString(response.getBody().get("id").asText());
    }

    private ResponseEntity<JsonNode> postWithKey(UUID userId, String amount, String key) {
        HttpHeaders headers = new HttpHeaders();
        headers.set("Idempotency-Key", key);
        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(
                Map.of("userId", userId, "merchantId", "m1", "category", "RETAIL",
                        "amount", new BigDecimal(amount)), headers);
        return rest.postForEntity("/api/v1/transactions", entity, JsonNode.class);
    }

    @Test
    void sequentialReplayReturnsTheOriginalResult() {
        UUID userId = createUser("idem-seq@example.com");

        ResponseEntity<JsonNode> first = postWithKey(userId, "100.00", "idem-seq-key");
        ResponseEntity<JsonNode> second = postWithKey(userId, "100.00", "idem-seq-key");

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(second.getBody().get("transactionId").asText())
                .isEqualTo(first.getBody().get("transactionId").asText());

        Integer rows = jdbcTemplate.queryForObject(
                "select count(*) from transactions where idempotency_key = ?", Integer.class, "idem-seq-key");
        assertThat(rows).isEqualTo(1);
    }

    @Test
    void concurrentSameKeyProcessesExactlyOnce() throws Exception {
        UUID userId = createUser("idem-race@example.com");

        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch startGun = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                startGun.await();
                ResponseEntity<JsonNode> response = postWithKey(userId, "100.00", "idem-race-key");
                assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
                return response.getBody().get("transactionId").asText();
            }));
        }
        startGun.countDown();

        List<String> ids = new ArrayList<>();
        for (Future<String> future : futures) {
            ids.add(future.get(30, TimeUnit.SECONDS));
        }
        pool.shutdown();
        assertThat(pool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();

        assertThat(ids).allMatch(id -> id.equals(ids.get(0)));
        Integer rows = jdbcTemplate.queryForObject(
                "select count(*) from transactions where idempotency_key = ?", Integer.class, "idem-race-key");
        assertThat(rows).isEqualTo(1);
    }

    @Test
    void keyReusedWithDifferentPayloadIs409() {
        UUID userId = createUser("idem-conflict@example.com");

        assertThat(postWithKey(userId, "100.00", "idem-conflict-key").getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(postWithKey(userId, "200.00", "idem-conflict-key").getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
    }
}
