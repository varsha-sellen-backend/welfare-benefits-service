package com.example.welfare.ledger;

public class UnbalancedTransactionException extends RuntimeException {

    public UnbalancedTransactionException(long sum) {
        super("Postings must sum to zero but sum to " + sum);
    }
}
