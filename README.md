# Payment Processing System

A backend for a digital bank: it processes transactions through a configurable
fraud-detection engine, persists a durable audit trail for every decision, and
manages user profiles (KYC status, approval limits). Java 21, Spring Boot 3.5,
PostgreSQL, Flyway, Docker Compose.

## Architecture

Clean layered architecture, one direction of dependency:

```
web (controllers, ProblemDetail advice)
  └─ service (TransactionService, UserService)
       ├─ fraud (FraudDetectionService + FraudRule strategies)
       └─ repository (Spring Data JPA)
            └─ PostgreSQL (Flyway-owned schema)
```

| Component | Responsibility |
|---|---|
| `TransactionController` / `UserController` | REST boundary, HTTP semantics only |
| `TransactionService` | Validation, idempotency, per-user locking, fraud evaluation, atomic persist |
| `FraudDetectionService` + 4 `FraudRule` classes | Strategy-pattern rule engine; rules are pure functions |
| `UserService` | Profile create/query/update with explicit validation |
| `GlobalExceptionHandler` | RFC 7807 `ProblemDetail` errors; fail-closed 503 policy |
| Flyway migrations | Schema ownership (`ddl-auto=validate` — drift fails the boot) |

**Request flow (`POST /api/v1/transactions`):**

1. Explicit validation (amount positive, ≤ 2 decimals, required fields).
2. Idempotency check: a known `Idempotency-Key` returns the stored result.
3. Open ONE database transaction; lock the user row (`SELECT ... FOR UPDATE`).
4. Count the user's recent transactions under the lock; build a `FraudContext`.
5. Evaluate ALL fraud rules; collect every rule that fired.
6. Persist the transaction row AND the audit row in the same transaction.
7. Commit; return the decision. Either both rows persist or neither does.

## Setup & Prerequisites

- **Docker + Docker Compose** — runs the whole stack with one command.
- **JDK 21 + Maven 3.8+** — only needed to build/test on the host.

## Running the Application

```bash
git clone <this-repo> && cd payment-processing-system
docker compose up --build
```

That starts PostgreSQL (with a healthcheck) and the app:

- API: `http://localhost:18096`
- Swagger UI: `http://localhost:18096/swagger-ui.html`
- OpenAPI spec: `http://localhost:18096/v3/api-docs` (also committed at `docs/openapi.yaml`)
- Health: `http://localhost:18096/actuator/health`

Data lives in the `pgdata` volume. Audit logs survive restarts:

```bash
docker compose restart app   # audit rows are still there afterwards
```

## API Endpoints

| Method | Path | Purpose | Success |
|---|---|---|---|
| POST | `/api/v1/users` | Create user | 201 + `Location` |
| GET | `/api/v1/users/{id}` | Query user | 200 |
| PATCH | `/api/v1/users/{id}` | Update name / KYC / approval limit | 200 |
| POST | `/api/v1/transactions` | Process transaction | 200 + decision |
| GET | `/api/v1/transactions/{id}` | Query transaction | 200 |

**HTTP semantics:** `APPROVED` / `FLAGGED` / `DECLINED` are *business outcomes*
and all return **200** with a `decision` field. Errors use `ProblemDetail`
(RFC 7807): 400 invalid input, 404 unknown resource, 409 duplicate email or
idempotency-key reuse with a different payload, 503 database unavailable
(fail-closed — the service never accepts what it cannot durably record).

### Examples

Create a user:

```bash
curl -s -X POST http://localhost:18096/api/v1/users \
  -H 'Content-Type: application/json' \
  -d '{"name":"Alice","email":"alice@example.com"}'
# 201 -> {"id":"<uuid>","kycStatus":"PENDING","approvalLimit":10000,...}
```

Process a transaction (use the returned user id):

```bash
curl -s -X POST http://localhost:18096/api/v1/transactions \
  -H 'Content-Type: application/json' \
  -d '{"userId":"<uuid>","merchantId":"m1","category":"RETAIL","amount":100.00}'
# 200 -> {"decision":"APPROVED","rulesTriggered":[],...}
```

A declined transaction is still HTTP 200:

```bash
curl -s -X POST http://localhost:18096/api/v1/transactions \
  -H 'Content-Type: application/json' \
  -d '{"userId":"<uuid>","merchantId":"m1","category":"RETAIL","amount":20000}'
# 200 -> {"decision":"DECLINED","rulesTriggered":[{"code":"HIGH_AMOUNT_WITHOUT_APPROVAL",...}]}
```

Safe retry with an idempotency key (replays return the original result):

```bash
curl -s -X POST http://localhost:18096/api/v1/transactions \
  -H 'Content-Type: application/json' -H 'Idempotency-Key: order-123' \
  -d '{"userId":"<uuid>","merchantId":"m1","category":"RETAIL","amount":100.00}'
```

Grant prior approval for large amounts (raises the user's limit):

```bash
curl -s -X PATCH http://localhost:18096/api/v1/users/<uuid> \
  -H 'Content-Type: application/json' \
  -d '{"kycStatus":"VERIFIED","approvalLimit":50000}'
```

## Fraud Rules

All thresholds are configurable in `application.properties` (`fraud.*`).

| # | Rule code | Behavior |
|---|---|---|
| 1 | `HIGH_AMOUNT_WITHOUT_APPROVAL` | DECLINE if amount > 10,000 without prior approval |
| 2 | `VELOCITY_LIMIT` | DECLINE if > 3 transactions from the same user within 60 s |
| 3 | `HIGH_RISK_CATEGORY` | DECLINE if high-risk category AND amount > 5,000 |
| 4 | `NEW_USER_LARGE_AMOUNT` | FLAG (allow) if amount > 5,000 and account < 30 days old |

Every rule is evaluated and every hit is recorded in the audit trail.
Aggregate: any DECLINE → `DECLINED`, else any FLAG → `FLAGGED`, else `APPROVED`.

**Spec interpretations (documented choices):**

- *Prior approval* (rule 1) is the user's `approvalLimit` (default 10,000).
  An amount above 10,000 is declined unless the limit covers it; raising the
  limit via `PATCH /users/{id}` models granting approval.
- *Velocity* (rule 2) counts all persisted attempts in the prior 60 seconds,
  excluding the current one, regardless of their decision. If the count is
  already ≥ 3, the current transaction would be the 4th and is declined.
  FLAGGED and DECLINED attempts count — they are still processing activity.
- *High-risk categories* (rule 3): `GAMBLING`, `CRYPTO`, `ADULT` by default,
  configurable via `fraud.high-risk-categories`; matching is case-insensitive.
- KYC status is tracked profile data; no rule gates on it in this spec.

## Running Tests

```bash
mvn verify
```

Runs 102 tests: unit tests (JUnit 5 + Mockito, rules/services/web layer) and
integration tests against a real PostgreSQL via **Testcontainers** (Docker
required). Integration coverage includes:

- all four rules end-to-end through the REST API,
- the concurrency race: 8 simultaneous submissions from one user → exactly
  3 approved, every attempt audited,
- idempotency: sequential replay, 8-thread same-key race (exactly one row),
  payload-mismatch conflict,
- audit durability over a fresh JDBC connection after commit.

## Code Coverage

JaCoCo is enforced in the build (`mvn verify` fails below the gate):

- gate: **line ≥ 75 %, branch ≥ 70 %**
- actual: **line 98.0 %, branch 90.2 %**

Report: `target/site/jacoco/index.html` after `mvn verify`.

## Design Decisions

The trade-offs below were chosen deliberately; alternatives are named so the
reasoning is explicit.

1. **Single PostgreSQL (no MongoDB).** The audit row is written in the SAME
   ACID transaction as the payment row — loss or divergence is structurally
   impossible, which is exactly the "never lose transaction data" requirement.
   Two databases would create a dual-write problem requiring an outbox pattern
   to solve; at this scale that is complexity with no functional gain. The
   challenge explicitly permits a single DB. *Scale-up path:* move audit to
   MongoDB via a transactional outbox in PostgreSQL + a relay worker with
   retries — payments never block on the audit store, eventual consistency.
2. **Strategy-pattern rules engine.** One class per rule implementing
   `FraudRule`, evaluated against a prebuilt `FraudContext`. Rules are pure
   functions: unit-testable with no mocks, and adding rule 5 means adding a
   class, not editing existing code. Alternatives rejected: an if/else chain
   (untestable in isolation) and a rules engine like Drools (opaque machinery,
   overkill for four rules).
3. **Synchronous audit writes.** Atomicity comes free from the database
   transaction; the cost is a few milliseconds. Async fire-and-forget would
   lose audit records on a crash — a spec violation. Async only earns its
   complexity when there is a second database to relay to (see outbox above).
4. **Pessimistic user-row lock for concurrency.** `SELECT ... FOR UPDATE` on
   the user serializes the velocity count + insert per user; other users stay
   fully parallel. Without it, two concurrent transactions can both read
   "3 in window" and both pass. Alternatives: optimistic locking (retry storms,
   more failure paths), in-JVM locks (silently break with > 1 instance), Redis
   locks (extra infra for a problem the row lock already solves).
5. **Fail-closed resilience.** Database unreachable or too slow → 503, accept
   nothing we cannot durably record; a bank never approves blind. Connection
   and query timeouts (5 s) plus a 10 s transaction timeout stop a slow DB
   from hanging threads. Fail-open was considered and rejected: it violates
   the audit requirement. Idempotency keys make client retries safe.
6. **200 + decision field for declines.** A decline is a successfully
   processed business outcome, not a transport error; 4xx stays reserved for
   bad requests. Clients parse one field instead of branching on status codes.
7. **Idempotency keys** (the chosen optional enhancement): a unique constraint
   plus stored-response replay. Concurrent same-key races are resolved by the
   constraint — the loser re-reads the winner's result.
8. **Explicit validation, Flyway-owned schema.** No Bean Validation
   annotations: every constraint is spelled out in the service layer and
   covered by a test. `ddl-auto=validate` makes entity/schema drift fail the
   boot instead of silently mutating the database.

## UML Class Diagram (domain model)

```mermaid
classDiagram
    class User {
        +UUID id
        +String name
        +String email
        +KycStatus kycStatus
        +BigDecimal approvalLimit
        +Instant createdAt
    }
    class Transaction {
        +UUID id
        +UUID userId
        +String merchantId
        +String category
        +BigDecimal amount
        +Decision decision
        +String idempotencyKey
        +Instant createdAt
    }
    class AuditLog {
        +UUID id
        +UUID transactionId
        +UUID userId
        +Decision decision
        +String rulesTriggered
        +String userContext
        +Instant createdAt
    }
    class Decision {
        <<enumeration>>
        APPROVED
        FLAGGED
        DECLINED
    }
    class KycStatus {
        <<enumeration>>
        PENDING
        VERIFIED
        REJECTED
    }
    class FraudRule {
        <<interface>>
        +code() String
        +evaluate(FraudContext) RuleResult
    }
    class FraudContext {
        +UUID userId
        +BigDecimal amount
        +String category
        +Instant userCreatedAt
        +BigDecimal approvalLimit
        +long recentTransactionCount
        +Instant now
    }
    class HighAmountWithoutApprovalRule
    class VelocityRule
    class HighRiskCategoryRule
    class NewUserLargeAmountRule
    class FraudDetectionService {
        +evaluate(FraudContext) FraudEvaluation
    }
    class TransactionService {
        +process(TransactionRequest, String) TransactionResponse
    }
    class UserService {
        +create(CreateUserRequest) UserResponse
        +update(UUID, UpdateUserRequest) UserResponse
    }

    User "1" --> "*" Transaction : userId
    Transaction "1" --> "1" AuditLog : transactionId
    User --> KycStatus
    Transaction --> Decision
    AuditLog --> Decision
    FraudRule <|.. HighAmountWithoutApprovalRule
    FraudRule <|.. VelocityRule
    FraudRule <|.. HighRiskCategoryRule
    FraudRule <|.. NewUserLargeAmountRule
    FraudDetectionService --> FraudRule : evaluates all
    FraudRule --> FraudContext : pure input
    TransactionService --> FraudDetectionService
    TransactionService --> User : locks row
    UserService --> User
```

## Project Structure

```
src/main/java/com/example/payments/
├── config/        FraudProperties (thresholds), OpenApiConfig
├── domain/        User, Transaction, AuditLog, Decision, KycStatus
├── repository/    Spring Data JPA repositories (incl. pessimistic-lock query)
├── fraud/         FraudRule, FraudContext, FraudDetectionService
│   └── rules/     the four rule implementations
├── service/       TransactionService, UserService (+ typed exceptions)
└── web/           controllers, DTO records, GlobalExceptionHandler
src/main/resources/
├── application.properties
└── db/migration/V1__initial_schema.sql
src/test/java/     unit tests + Testcontainers integration tests
```
