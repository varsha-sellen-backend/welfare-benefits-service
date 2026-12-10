package com.example.welfare.allocation;

public class BatchConflictException extends RuntimeException {

    public BatchConflictException(String batchId) {
        super("Batch " + batchId + " was already submitted with different content");
    }
}
