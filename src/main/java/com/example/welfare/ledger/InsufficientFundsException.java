package com.example.welfare.ledger;

import java.util.UUID;

public class InsufficientFundsException extends RuntimeException {

    private final UUID accountId;

    public InsufficientFundsException(UUID accountId, long balance) {
        super("Account %s has %d minor units, not enough for this transaction".formatted(accountId, balance));
        this.accountId = accountId;
    }

    public UUID accountId() {
        return accountId;
    }
}
