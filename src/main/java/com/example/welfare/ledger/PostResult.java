package com.example.welfare.ledger;

import java.util.UUID;

/** Outcome of a posting attempt that does not throw for business rejections. */
public record PostResult(Status status, UUID transactionId, UUID rejectedAccountId) {

    public enum Status {
        APPLIED,
        /** A transaction with the same reference already exists; nothing was changed. */
        ALREADY_APPLIED,
        INSUFFICIENT_FUNDS
    }

    static PostResult applied(UUID transactionId) {
        return new PostResult(Status.APPLIED, transactionId, null);
    }

    static PostResult alreadyApplied(UUID transactionId) {
        return new PostResult(Status.ALREADY_APPLIED, transactionId, null);
    }

    static PostResult insufficientFunds(UUID accountId) {
        return new PostResult(Status.INSUFFICIENT_FUNDS, null, accountId);
    }

    public boolean isApplied() {
        return status == Status.APPLIED || status == Status.ALREADY_APPLIED;
    }
}
