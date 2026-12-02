# AGENTS.md

Guidance for agents changing this repository. Read README.md for the human
overview; this file lists the invariants and the commands that actually verify
them.

## Invariants — do not break

- **Flyway owns the schema.** `spring.jpa.hibernate.ddl-auto=validate`.
  Schema changes go in a NEW `V<n>__*.sql` migration; never edit an applied one.
- **Audit is atomic with the payment.** The audit row is written in the SAME
  database transaction as the transaction row (`TransactionService.doProcess`
  inside `TransactionTemplate`). Never split it into async/fire-and-forget —
  "never lose transaction data" is the spec's hard constraint.
- **Rules are pure.** `FraudRule` implementations read only `FraudContext`,
  never repositories. A new rule = a new class with `@Order`, no edits to
  existing rules. All rules are evaluated; every hit is audited.
- **Per-user concurrency.** The velocity count and insert happen under
  `UserRepository.findByIdForUpdate` (pessimistic row lock). Keep the count
  inside that lock or the race returns.
- **Explicit validation.** No Bean Validation annotations; constraints are
  spelled out in the service layer, each covered by a test. Errors map to
  `ProblemDetail` in `GlobalExceptionHandler`.
- **HTTP semantics.** APPROVED/FLAGGED/DECLINED are business outcomes → 200.
  4xx = bad request/conflict, 503 = fail-closed on DB trouble. Never approve
  or accept what cannot be durably persisted.
- **Config style.** `application.properties` only (no YAML). DTOs are records.
  Money is `BigDecimal` (never double); timestamps are `timestamptz` UTC.
- **No internals in responses.** No stack traces, paths or internal
  identifiers in error bodies.

## Verify

```bash
mvn verify                 # 102 tests + JaCoCo gate (line >=75%, branch >=70%); needs Docker for Testcontainers
docker compose up --build  # full stack, API on http://localhost:18096
```

Coverage report: `target/site/jacoco/index.html`.
OpenAPI: `docs/openapi.yaml` (regenerate from a running app:
`curl http://localhost:18096/v3/api-docs.yaml`).

## Layout

`config` thresholds/OpenAPI · `domain` entities/enums · `repository` JPA ·
`fraud` rule engine (`fraud/rules` implementations) · `service` orchestration ·
`web` controllers/DTOs/error advice · `src/test` unit + `integration`
(Testcontainers, singleton container in `AbstractIntegrationTest`).
