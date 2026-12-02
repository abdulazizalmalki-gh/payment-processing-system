package com.example.payments.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Durable audit record. Written in the SAME database transaction as the
 * {@link Transaction} it describes, so payment and audit can never diverge.
 */
@Entity
@Table(name = "audit_logs")
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AuditLog {

    @Id
    private UUID id;

    @Column(name = "transaction_id")
    private UUID transactionId;

    @Column(name = "user_id")
    private UUID userId;

    @Enumerated(EnumType.STRING)
    private Decision decision;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "rules_triggered", columnDefinition = "jsonb")
    private String rulesTriggered;

    /** Snapshot of the user context at decision time (KYC, account age, approval limit). */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "user_context", columnDefinition = "jsonb")
    private String userContext;

    private BigDecimal amount;

    @Column(name = "merchant_id")
    private String merchantId;

    private String category;

    @Column(name = "created_at")
    private Instant createdAt;

    public AuditLog(Transaction transaction, String userContextJson) {
        this.id = UUID.randomUUID();
        this.transactionId = transaction.getId();
        this.userId = transaction.getUserId();
        this.decision = transaction.getDecision();
        this.rulesTriggered = transaction.getRulesTriggered();
        this.userContext = userContextJson;
        this.amount = transaction.getAmount();
        this.merchantId = transaction.getMerchantId();
        this.category = transaction.getCategory();
        this.createdAt = transaction.getCreatedAt();
    }
}
