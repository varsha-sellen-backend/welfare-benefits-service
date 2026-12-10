package com.example.welfare.allocation;

public class BatchInProgressException extends RuntimeException {

    public BatchInProgressException(String batchId) {
        super("Batch " + batchId + " is already being processed");
    }
}
