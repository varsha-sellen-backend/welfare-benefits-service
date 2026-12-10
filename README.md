# welfare-benefits-service

A simulation of an employer benefits (welfare) platform. Employers register and fund a budget, enrol
employees in bulk, and allocate benefits in large batches. Employees then spend those benefits through
authorization, capture and refund. No real money and no tax advice: the caps are configurable examples.

Built as a learning project for the employer-benefits domain, spec-first and test-first. The spec is
[specs/welfare-benefits-service.md](specs/welfare-benefits-service.md), the working rules are in
[CLAUDE.md](CLAUDE.md), and the log of what AI produced and what I changed is
[AI_WORKFLOW.md](AI_WORKFLOW.md).

**Stack:** Java 21, Spring Boot 3.5, Spring Batch, PostgreSQL 16, Kafka, Flyway, Testcontainers, Micrometer.

## What it does

| # | Criterion | Where |
|---|-----------|-------|
| 1 | Employer registration: VAT validation (Italian check digit), PENDING → ACTIVE via mock verification, no duplicate VAT, RFC 7807 errors | `employer/` |
| 2 | Bulk enrolment with a per-row ACCEPTED or REJECTED result and reason | `employee/` |
| 3 | Double-entry ledger in integer minor units; nothing negative except the contribution source; everything sums to zero | `ledger/`, [ADR 0001](docs/adr/0001-double-entry-ledger.md) |
| 4 | Idempotent allocation batches; an interrupted batch resumes to the same result | `allocation/` |
| 5 | 50,000-line batches as restartable Spring Batch chunks; [measured results](docs/PERFORMANCE.md) | `allocation/AllocationJobConfig`, [ADR 0002](docs/adr/0002-spring-batch-for-allocations.md) |
| 6 | Versioned rules: yearly cap and per-category caps, with reason codes | `rules/` |
| 7 | Authorize, capture, void, refund; concurrent spends never overdraw a wallet (optimistic locking) | `spending/` |
| 8 | Gradual rollout by deterministic bucketing, plus shadow mode with a difference report | `rollout/`, [ADR 0003](docs/adr/0003-shadow-mode-before-rollout.md) |
| 9 | `benefit.allocated` and `benefit.spent` events through a transactional outbox; nightly reconciliation | `outbox/`, `reconciliation/` |
| 10 | Micrometer metrics, health indicators, `batchId` on every log line, ADRs | `observability/`, `docs/adr/` |

## Run the tests

Docker must be running. Testcontainers starts PostgreSQL and Kafka. Nothing is mocked at the database.

```bash
mvn test                    # 86 tests
mvn test -Pperformance      # only the 50,000-line measured run (takes a few minutes)
```

## Run the service

```bash
docker compose up -d        # PostgreSQL on 5432, Kafka on 9092
mvn spring-boot:run
```

A walk through the main flow, with amounts in cents:

```bash
# 1. Register an employer. It starts PENDING; the mock verifier makes it ACTIVE within about 10 seconds
curl -X POST localhost:8080/employers -H 'content-type: application/json' \
  -d '{"legalName":"Demo S.r.l.","vatNumber":"IT12345678903"}'

# 2. Fund it
curl -X POST localhost:8080/employers/$EMPLOYER/fundings -H 'content-type: application/json' \
  -d '{"amountMinor":100000,"reference":"fund-1"}'

# 3. Enrol employees (partial success: each row is reported)
curl -X POST localhost:8080/employers/$EMPLOYER/employees/bulk -H 'content-type: application/json' \
  -d '{"employees":[{"externalRef":"E-1","fiscalCode":"RSSMRA80A01H501U","firstName":"Mario","lastName":"Rossi","email":"mario@example.com"}]}'

# 4. Allocate (resubmitting the same batchId returns the same result and applies nothing again)
curl -X POST localhost:8080/employers/$EMPLOYER/allocation-batches -H 'content-type: application/json' \
  -d '{"batchId":"2026-12-meal","lines":[{"employeeId":"'$EMPLOYEE'","category":"MEAL","amountMinor":20000}]}'

# 5. Spend: authorize, then capture
curl -X POST localhost:8080/employees/$EMPLOYEE/spends -H 'content-type: application/json' \
  -d '{"merchantId":"'$MERCHANT'","amountMinor":1500,"idempotencyKey":"pos-1"}'
curl -X POST localhost:8080/spends/$SPEND/capture -H 'content-type: application/json' -d '{"amountMinor":1500}'

# Rules, rollouts, reconciliation, observability
curl -X POST localhost:8080/benefit-rules -H 'content-type: application/json' \
  -d '{"yearlyCapMinor":250000,"categoryCaps":{"MEAL":100000}}'
curl -X POST localhost:8080/rollouts -H 'content-type: application/json' \
  -d '{"candidateVersion":2,"percentage":20,"mode":"SHADOW"}'
curl localhost:8080/rollouts/1/shadow-report
curl -X POST localhost:8080/reconciliation/runs
curl localhost:8080/actuator/health
curl localhost:8080/actuator/prometheus | grep welfare_
```

## Design notes

- **Money** is `long` minor units everywhere: in Java, in SQL (`bigint`) and in events.
- **Consistency:** ledger postings, usage totals, line statuses and outbox events for a chunk commit in
  one PostgreSQL transaction. Balances and spends use version columns; conflicts are retried against
  fresh data, never overwritten.
- **Idempotency** comes in layers: batch id plus content hash, a unique ledger reference per line, an
  idempotency key per authorization, and an `eventId` header for consumers.
- **Rules** are immutable versions. Each batch stores the rule plan it started with.

## Known limits

- Throughput has not been tuned; see [docs/PERFORMANCE.md](docs/PERFORMANCE.md) for what was measured and
  where the time goes.
- Fiscal codes are format-checked only (no check character). VAT numbers other than Italian are
  format-checked only. Verification is a mock.
- Line metrics count attempts, so a chunk that is rolled back and retried is counted twice.
- Shadow mode compares rules against live usage totals, not a full replay of the candidate's history.
- There is no authentication; it is a simulation.
