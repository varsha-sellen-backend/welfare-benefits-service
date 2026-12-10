# Performance runs (criterion 5)

Only numbers printed by a real run go here, copied from the test output.

Command: `mvn clean test -Pperformance` (runs `FiftyThousandAllocationsTest` only).
The test enrols 50,000 employees, funds one employer, submits one 50,000-line allocation batch and
times `AllocationBatchService.submit` until the Spring Batch job completes. All lines must be APPLIED
and the ledger must sum to zero, or the test fails.

| Date | Environment | Output line |
|------|-------------|-------------|
| 2026-12-10 | Linux cloud container, 4 CPUs, PostgreSQL 16 in Docker on the same host (Testcontainers) | `MEASURED: 50000 allocation lines in 137846 ms = 363 lines/s (chunk size 500, 4 CPUs)` |
| 2026-12-10 | Same container, second run (with an experimental read-first account lookup that was then reverted) | `MEASURED: 50000 allocation lines in 169699 ms = 295 lines/s (chunk size 500, 4 CPUs)` |

The two runs differ by about 20%, so treat these as one environment's order of magnitude rather than a
benchmark. Nothing has been tuned yet. Each line currently costs about 15 SQL round trips (enrolment
check, usage lock, account lookups, optimistic balance updates, journal inserts, line status), all on one
thread, and every line updates the same employer funding row. The obvious next steps would be to
aggregate the funding debit per chunk, batch the inserts, and partition the step. None of these has been
measured.
