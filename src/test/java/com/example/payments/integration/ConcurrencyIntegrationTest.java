package com.example.payments.integration;

import com.example.payments.domain.Decision;
import com.example.payments.service.TransactionService;
import com.example.payments.service.UserService;
import com.example.payments.web.dto.CreateUserRequest;
import com.example.payments.web.dto.TransactionRequest;
import com.example.payments.web.dto.UserResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * THE race condition the challenge is about: concurrent transactions from the
 * same user must not both slip past the velocity rule. With the pessimistic
 * user-row lock, exactly 3 of N simultaneous submissions are approved.
 */
class ConcurrencyIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TransactionService transactionService;

    @Autowired
    private UserService userService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void concurrentSubmissionsAllowExactlyThreeApprovals() throws Exception {
        UserResponse user = userService.create(new CreateUserRequest("Race User", "race@example.com", null, null));

        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch startGun = new CountDownLatch(1);
        List<Future<Decision>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                startGun.await();
                return transactionService.process(
                        new TransactionRequest(user.id(), "m1", "RETAIL", new BigDecimal("10.00")), null)
                        .decision();
            }));
        }
        startGun.countDown();

        List<Decision> decisions = new ArrayList<>();
        for (Future<Decision> future : futures) {
            decisions.add(future.get(30, TimeUnit.SECONDS));
        }
        pool.shutdown();
        assertThat(pool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();

        long approved = decisions.stream().filter(d -> d == Decision.APPROVED).count();
        long declined = decisions.stream().filter(d -> d == Decision.DECLINED).count();
        assertThat(approved).isEqualTo(3);
        assertThat(declined).isEqualTo(threads - 3);

        // every attempt — approved or declined — is persisted with an audit row
        Integer transactionCount = jdbcTemplate.queryForObject(
                "select count(*) from transactions where user_id = ?", Integer.class, user.id());
        Integer auditCount = jdbcTemplate.queryForObject(
                "select count(*) from audit_logs where user_id = ?", Integer.class, user.id());
        assertThat(transactionCount).isEqualTo(threads);
        assertThat(auditCount).isEqualTo(threads);
    }
}
