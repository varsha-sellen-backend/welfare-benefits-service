# ADR 0003: Shadow a new rule before rolling it out

Status: accepted · Date: 2026-12-10

## Context
Benefit rules (yearly and per-category caps) change, and a wrong cap either blocks benefits employees
are entitled to or lets through allocations that should have been refused. Mistakes affect real people
and cannot be cleanly undone once money has moved.

## Decision
A new rule version can run in two modes, for a percentage of employers chosen by deterministic
bucketing (`SHA-256(salt:employerId) mod 100 < percentage`):
- SHADOW: the live rule decides; the candidate is evaluated on the same inputs and every comparison is
  stored. A report groups the differences by kind (live allows and candidate rejects, the opposite, or a
  different reason) with samples.
- ROLLOUT: the candidate decides for employers inside the percentage.

Raising the percentage only adds employers, so nobody flips between rules. At most one rollout is active
at a time. Each batch stores the rule plan it started with, so a resumed batch is judged by the same
rules.

## Consequences
- The impact of a rule change is visible as data before it moves any money.
- Shadow mode compares both rules against the live usage totals; it does not simulate the totals the
  candidate would have produced over time. The report says what would differ today, not a full replay.
- Rule evaluation must stay a pure function of its inputs, so that both rules can be compared.
