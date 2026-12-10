package com.example.welfare.allocation;

/** The allocation job stopped before finishing. Resubmitting the same batch restarts it. */
public class BatchProcessingException extends RuntimeException {

    public BatchProcessingException(String batchId, String status, String causes) {
        super("Batch " + batchId + " stopped with status " + status + ": " + causes);
    }
}
