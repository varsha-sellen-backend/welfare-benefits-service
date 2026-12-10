# Review pass, criterion 11: baseline

Measured on 2026-12-10 in a Linux cloud container (4 CPUs, PostgreSQL 16 and Kafka in Docker on the same
host). No production code was changed for these measurements. Every number below was printed by a test.

## Measured

| What | Command | Printed result |
|------|---------|----------------|
| 50,000-line batch, chunk size 500 | `mvn test -Pperformance -Dtest=FiftyThousandAllocationsTest` | `MEASURED: 50000 allocation lines in 144516 ms = 346 lines/s (chunk size 500, 4 CPUs)` |
| SQL round trips, chunk size 500 | `mvn test -Pperformance -Dtest='QueriesPerChunkBaselineTest*'` | `2000 lines, 4 chunks, 36059 SQL round trips in submit, 9014.8 per chunk, 18.03 per line` |
| SQL round trips, chunk size 100 | same | `2000 lines, 20 chunks, 36123 SQL round trips in submit, 1806.2 per chunk, 18.06 per line` |

Earlier runs of the same 50,000-line test printed 363 and 295 lines/s (docs/PERFORMANCE.md), so
run-to-run variation in this environment is roughly ±10 to 20%.

Queries per chunk grow linearly with chunk size: about 18 per line plus about 6 Spring Batch metadata
statements per chunk. The round trips are counted by a test-only DataSource proxy
(`src/test/.../performance/QueryCounter.java`; a JDBC batch counts as one).

### Round trips per line (2,000-line run, chunk size 500)

| Per line | Statement | Comes from |
|---------:|-----------|------------|
| 2 | `select id, type, balance_minor, version from accounts where id = ?` | `LedgerService.java:112` |
| 2 | `insert into accounts ... on conflict do nothing` | `LedgerRepository.java:22` via `LedgerService.java:62-63` |
| 2 | `select id from accounts where type = ? and owner_id = ?` | `LedgerRepository.java:29` (after every insert) |
| 2 | `update accounts set balance_minor = ?, version = version + 1 ...` | `LedgerService.java:122` |
| 2 | `insert into postings ...` | `LedgerService.java:130` |
| 1 | `select id from journal_transactions where reference = ?` | `LedgerService.java:103` |
| 1 | `insert into journal_transactions ...` | `LedgerService.java:127` |
| 1 | `select exists (... employees where id = ? and employer_id = ?)` | `AllocationLineHandler.java:53` |
| 1 | `insert into employee_benefit_usage ... on conflict do nothing` | `BenefitUsageRepository.java:28` |
| 1 | `select category, total_minor from employee_benefit_usage ... for update` | `BenefitUsageRepository.java:37` |
| 1 | `update employee_benefit_usage set total_minor = total_minor + ?` | `BenefitUsageRepository.java:53` |
| 1 | `update allocation_lines set status = ? ...` | `AllocationLineHandler.java:77, 90, 98` |
| 1 | `insert into outbox_events ...` | `AllocationLineHandler.java:78` |
| **18** | | |

Category caps are not a per-row query today: `BenefitRuleService` caches each rule version in a map,
and the run above read `rule_versions` and `rule_category_caps` once per batch.

## Findings

### Loops that issue queries per row (the effective nested loops)
There is no loop nested inside another loop in the source. The cost comes from a loop over rows where
each iteration makes several database round trips, which behaves like a nested loop over rows × queries.

1. `AllocationJobConfig.java:92`: `chunk.forEach(handler::apply)` runs `AllocationLineHandler.apply`
   (`AllocationLineHandler.java:52-99`) once per line, with 18 round trips each.
   *Problem:* the cost per chunk is 18 × chunk size, and the round-trip latency dominates.
   *Fix:* turn the writer into a chunk-level operation: load what the chunk needs in a few set-based
   queries, decide in memory, and write with JDBC batches.
2. `AllocationLineHandler.java:53`: the enrolment check is one `exists` query per line.
   *Fix:* one `select id from employees where employer_id = ? and id = any(?)` per chunk into a
   `HashSet<UUID>`, then `contains` per line.
3. `LedgerService.java:62-63` → `LedgerRepository.java:22-29`: `openAccount` is an insert plus a select
   per account per line (4 round trips per allocation), even when the account already exists.
   *Fix:* one query per chunk loading the funding account and all wallets for the chunk's employees into
   a `HashMap<UUID, AccountRow>` keyed by owner, and create the missing wallets in one batch.
4. `LedgerService.java:112` and `:122`: each posting loads its account and updates it on its own, so
   the employer funding row is read and written once per line (500 times per chunk).
   *Fix:* keep balances in the chunk's map, apply all postings in memory, then write one update per
   touched account at the end of the chunk with the version check (the funding account becomes one
   update per chunk instead of 500).
5. `LedgerService.java:103`: duplicate check by reference, one select per line.
   *Fix:* rely on the unique constraint on insert, or load the chunk's existing references with one
   `reference = any(?)` query into a `HashSet`.
6. `LedgerService.java:127-130`, `AllocationLineHandler.java:77-78`, `BenefitUsageRepository.java:53`:
   journal, postings, line status, outbox and usage writes are one statement each per line.
   *Fix:* collect them during the chunk and send each as one JDBC batch per chunk.
7. `BenefitUsageRepository.java:28-47`: usage rows are upserted and locked per line.
   *Fix:* upsert and lock all `(employee, year, category)` rows for the chunk in one statement each,
   ordered by key to keep the lock order stable, into a `HashMap`, and update totals in memory.
8. `OutboxPublisher.java:67-69`: per event, a synchronous `send().get()` and an `update`.
   *Fix:* send the page asynchronously, wait for all futures, then mark the page with one
   `update ... where id = any(?)`.
9. `EnrolmentService.java:56-72`: one insert per accepted row (up to 10,000 per request).
   *Fix:* validate in memory, then one batched insert with `on conflict do nothing returning`.
10. `EmployerVerificationJob.java:28` → `:35`, `:42`: a find and an update per pending employer. Low
   volume (100 per run), so it's acceptable as it is; a single `update ... returning` would do it.

Small, not worth changing: `AllocationBatchService.java:77-78` streams the result lines twice to count
APPLIED and REJECTED (one pass with a counter would do), and `LedgerService.java:99/109/111/119/129`
loops several times over the 2 to 3 postings of a transaction.

### Duplicated blocks
11. Positive-amount checks are written three times: `AllocationBatchRequest.java:19-23`,
    `SpendService.java:48-50`, `LedgerService.java:156-159` (plus `@Positive` on the request DTOs).
    *Fix:* one shared validation component used by allocation and spending (criterion 13).
12. "May this employee receive or spend benefits?" is checked two different ways:
    `AllocationLineHandler.java:53` (`isEnrolled` with the employer) and `SpendService.java:54`
    (`exists` without the employer). *Fix:* one component with one meaning, so the rules can't drift.
13. Blank-string checks are repeated: `AllocationBatchRequest.java:13`, `SpendService.java:51`,
    `EmployerService.java:25`, `EnrolmentService.java:116`. *Fix:* the same shared validator.
14. Ledger references are built in two places with two formats: `AllocationLineHandler.java:48-50`
    (`alloc:<batch>:<line>`) and `SpendService.java:163-165` (`spend:<id>:<step>`), and the
    reconciliation SQL rebuilds the allocation format by hand (`ReconciliationChecks.java`, the
    APPLIED_LINE_WITHOUT_LEDGER_ENTRY query). *Fix:* one `LedgerReferences` helper used everywhere.
15. `LedgerService.java:39-46` (`fundEmployer`) and `:60-67` (`tryAllocate`) repeat the body of
    `tryTransfer` (`:70-77`): open two accounts, post two opposite legs. *Fix:* call `tryTransfer`.
16. The unpublished-outbox count query appears twice: `WelfareMetrics.java` (gauge) and
    `OutboxHealthIndicator.java`. *Fix:* one repository method.
17. Test code: `executionsFor(...)` is duplicated in `AllocationJobTest` and `AllocationJobRestartTest`.
    *Fix:* move it to a test helper.
