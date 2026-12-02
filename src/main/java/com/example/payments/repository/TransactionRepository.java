package com.example.payments.repository;

import com.example.payments.domain.Transaction;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface TransactionRepository extends JpaRepository<Transaction, UUID> {

    Optional<Transaction> findByIdempotencyKey(String idempotencyKey);

    /** All persisted attempts (any decision) by the user since the given instant. */
    @Query("select count(t) from Transaction t where t.userId = :userId and t.createdAt >= :since")
    long countRecent(@Param("userId") UUID userId, @Param("since") Instant since);
}
