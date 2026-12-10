package com.example.welfare.ledger;

import java.util.UUID;

/** One leg of a journal transaction. Negative amounts debit the account, positive amounts credit it. */
public record Posting(UUID accountId, long amountMinor) {
}
