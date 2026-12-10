# welfare-benefits-service

A simulation of an employer benefits (welfare) platform. Employers register, enrol employees, allocate benefit budgets in bulk, and employees spend them. No real money, no legal advice: the caps are configurable examples.

Stack: Java 21, Spring Boot 3, Spring Batch, PostgreSQL, Kafka, Flyway, Testcontainers, Micrometer.

## Acceptance criteria (one at a time, failing test first)

1. POST /employers registers an employer (legal name, VAT number with format validation). Status starts as PENDING and becomes ACTIVE after a mock verification step. The same VAT number never creates a second employer. Errors use RFC 7807.
2. Employers enrol employees in bulk. The response reports each row as accepted or rejected with a reason (partial success).
3. A double-entry ledger in integer minor units. Allocating a benefit debits the employer funding account and credits the employee wallet. No account can go negative, and the sum of all accounts is always zero.
4. Allocation batches are idempotent. Re-submitting the same batch id never applies twice, and a batch interrupted halfway resumes with the same final result (retry test).
5. A batch of 50,000 allocations is processed in restartable chunks with Spring Batch. Report throughput only from a real measured run.
6. Configurable benefit rules: a yearly cap per employee and a cap per category (for example meal, transport, wellness). An allocation over a cap is rejected with a clear reason code.
7. Employee spending uses authorization, capture and refund. Two concurrent spends can never overdraw a wallet (optimistic locking, tested with concurrent requests).
8. Gradual rollout: a new rule version rolls out to a percentage of employers with deterministic bucketing. A shadow mode computes the new rule without applying it and reports the differences against the live rule.
9. benefit.allocated and benefit.spent events are published to Kafka through a transactional outbox. A nightly reconciliation job checks the ledger invariants and reports any discrepancy.
10. Micrometer metrics (batches, chunk latency, rejections), health checks and batchId in every log line. A docs/adr folder with three short decision records: why double-entry, why Spring Batch, why shadow rollout.

## Out of scope
Real payments, real tax rules, UI, anything that handles real money.
