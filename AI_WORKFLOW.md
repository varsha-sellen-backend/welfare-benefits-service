# AI workflow log

One line per criterion: what I asked, what Claude produced, what I changed or rejected and why.

- **C3 ledger.** Asked: build the whole project, criteria 3, 4, 8 first. Claude produced: double-entry ledger (accounts, journal_transactions, postings), optimistic locking on a version column, unique transaction reference, 6 Testcontainers tests written first (red: compile failure). Claude's call, needs my review: the spec says "no account negative" and "sum is zero", which together only allow zero balances, so an EMPLOYER_CONTRIBUTION source account is the one type allowed to go negative. Changed or rejected: _to fill in after my review._
