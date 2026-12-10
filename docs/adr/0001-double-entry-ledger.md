# ADR 0001: Keep balances in a double-entry ledger

Status: accepted · Date: 2026-12-10

## Context
Employers fund budgets, allocations move money to employees, and employees spend it. A wrong balance
here means someone receives money they should not, or loses money they should have. The spec requires
integer minor units, no negative accounts, and a total that always sums to zero.

## Decision
Every movement is a journal transaction made of postings that sum to zero. Account balances are a
cached sum of their postings, updated in the same database transaction, using a version column for
optimistic locking. A transaction reference is unique, which makes retries harmless.

A ledger where nothing may be negative and everything sums to zero can only contain zeros. So money
enters through one account type, `EMPLOYER_CONTRIBUTION`, the only type allowed to go negative. Its
balance is minus what the employer has paid in.

## Consequences
- The two invariants can be checked with SQL at any time; the nightly reconciliation does exactly that.
- Holds, merchant settlement and refunds are ordinary account types rather than special cases.
- Each movement costs a few more writes than updating one balance column would.
- Every new feature must express itself as postings. That is a deliberate constraint.
