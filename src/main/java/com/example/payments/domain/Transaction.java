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

@Entity
@Table(name = "transactions")
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Transaction {

    @Id
    private UUID id;

    @Column(name = "user_id")
    private UUID userId;

    @Column(name = "merchant_id")
    private String merchantId;

    private String category;

    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    private Decision decision;

    /** JSON array of triggered rules, stored as jsonb. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "rules_triggered", columnDefinition = "jsonb")
    private String rulesTriggered;

    @Column(name = "idempotency_key")
    private String idempotencyKey;

    @Column(name = "created_at")
    private Instant createdAt;

    public Transaction(UUID userId, String merchantId, String category, BigDecimal amount,
                       Decision decision, String rulesTriggeredJson, String idempotencyKey, Instant createdAt) {
        this.id = UUID.randomUUID();
        this.userId = userId;
        this.merchantId = merchantId;
        this.category = category;
        this.amount = amount;
        this.decision = decision;
        this.rulesTriggered = rulesTriggeredJson;
        this.idempotencyKey = idempotencyKey;
        this.createdAt = createdAt;
    }
}
