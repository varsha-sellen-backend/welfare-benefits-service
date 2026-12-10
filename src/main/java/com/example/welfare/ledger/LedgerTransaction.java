package com.example.welfare.ledger;

import java.util.UUID;

/**
 * Result of posting a transaction.
 *
 * @param applied false when a transaction with the same reference already existed and nothing was changed
 */
public record LedgerTransaction(UUID id, String reference, boolean applied) {
}
