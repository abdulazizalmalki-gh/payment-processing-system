-- Users: profile, KYC status and per-user approval limit.
CREATE TABLE users (
    id             UUID PRIMARY KEY,
    name           VARCHAR(200)  NOT NULL,
    email          VARCHAR(320)  NOT NULL UNIQUE,
    kyc_status     VARCHAR(20)   NOT NULL,
    approval_limit NUMERIC(19,2) NOT NULL,
    created_at     TIMESTAMPTZ   NOT NULL
);

-- Transactions: one row per processed attempt (APPROVED / FLAGGED / DECLINED).
-- idempotency_key is unique so duplicate submissions can never double-process.
CREATE TABLE transactions (
    id              UUID PRIMARY KEY,
    user_id         UUID          NOT NULL REFERENCES users(id),
    merchant_id     VARCHAR(200)  NOT NULL,
    category        VARCHAR(100)  NOT NULL,
    amount          NUMERIC(19,2) NOT NULL,
    decision        VARCHAR(20)   NOT NULL,
    rules_triggered JSONB         NOT NULL DEFAULT '[]',
    idempotency_key VARCHAR(200)  UNIQUE,
    created_at      TIMESTAMPTZ   NOT NULL
);

-- Supports the velocity rule: count a user's transactions in a time window.
CREATE INDEX idx_transactions_user_created ON transactions(user_id, created_at DESC);

-- Audit log: written in the SAME transaction as the payment row, so the two
-- can never diverge. Survives restarts (durable PostgreSQL storage).
CREATE TABLE audit_logs (
    id              UUID PRIMARY KEY,
    transaction_id  UUID          NOT NULL UNIQUE REFERENCES transactions(id),
    user_id         UUID          NOT NULL,
    decision        VARCHAR(20)   NOT NULL,
    rules_triggered JSONB         NOT NULL DEFAULT '[]',
    user_context    JSONB         NOT NULL,
    amount          NUMERIC(19,2) NOT NULL,
    merchant_id     VARCHAR(200)  NOT NULL,
    category        VARCHAR(100)  NOT NULL,
    created_at      TIMESTAMPTZ   NOT NULL
);
