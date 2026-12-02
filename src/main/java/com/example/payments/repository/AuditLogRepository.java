package com.example.payments.repository;

import com.example.payments.domain.AuditLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface AuditLogRepository extends JpaRepository<AuditLog, UUID> {

    Optional<AuditLog> findByTransactionId(UUID transactionId);
}
