package com.example.welfare.reconciliation;

public enum DiscrepancyType {
    /** The balances of all accounts do not add up to zero. */
    LEDGER_NOT_ZERO_SUM,
    /** An account's stored balance differs from the sum of its postings. */
    ACCOUNT_BALANCE_MISMATCH,
    /** A journal transaction's postings do not add up to zero. */
    UNBALANCED_TRANSACTION,
    /** An account that must never go negative is negative. */
    NEGATIVE_BALANCE,
    /** An allocation line is APPLIED but the ledger has no transaction for it. */
    APPLIED_LINE_WITHOUT_LEDGER_ENTRY,
    /** An employee's yearly usage total differs from the sum of their applied lines. */
    USAGE_TOTAL_MISMATCH
}
