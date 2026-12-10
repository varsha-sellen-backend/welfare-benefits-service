# ADR 0002: Run allocation batches as Spring Batch jobs

Status: accepted · Date: 2026-12-10

## Context
Employers allocate benefits in large files: the spec's target is 50,000 lines in one batch. A batch can
be interrupted halfway through, and resubmitting it must neither apply a line twice nor skip one.

## Decision
A batch is stored first (lines PENDING), then processed by one Spring Batch job per batch, with the batch
id as the identifying job parameter. A keyset-paged reader reads PENDING lines in line order. Each chunk is
one database transaction that commits ledger postings, usage totals, outbox events and line statuses
together. A failed job restarts as the same job instance from its last committed chunk.
Idempotency does not depend on Spring Batch alone: every line also has a unique ledger reference.

## Consequences
- Restart, chunk boundaries, retry on optimistic-lock conflicts and execution history come from a
  well-known framework instead of hand-written loops (the first version was a hand-written loop; the
  same resume tests pass against both).
- Spring Batch adds its own metadata tables and its own concepts to learn.
- One job runs on one thread today. Partitioning by employee would be the next step if throughput
  matters. The current measured numbers are in docs/PERFORMANCE.md.
