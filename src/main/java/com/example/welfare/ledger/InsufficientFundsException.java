package com.example.welfare.ledger;

import java.util.UUID;

public class InsufficientFundsException extends RuntimeException {

    private final UUID accountId;

    public InsufficientFundsException(UUID accountId, long balance, long change) {
        super("Account %s has %d minor units, cannot apply %d".formatted(accountId, balance, change));
        this.accountId = accountId;
    }

    public UUID accountId() {
        return accountId;
    }
}
