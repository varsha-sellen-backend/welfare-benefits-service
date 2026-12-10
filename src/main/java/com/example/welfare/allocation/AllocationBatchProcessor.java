package com.example.welfare.allocation;

import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Applies the pending lines of a batch in chunks, one database transaction per chunk.
 *
 * <p>A crash rolls back the current chunk only. Lines already committed stay APPLIED or REJECTED, so
 * running the processor again continues with the remaining PENDING lines and reaches the same result.
 */
@Component
class AllocationBatchProcessor {

    private final AllocationBatchRepository repository;
    private final AllocationLineHandler handler;
    private final TransactionTemplate transactions;
    private final int chunkSize;

    AllocationBatchProcessor(AllocationBatchRepository repository, AllocationLineHandler handler,
                             TransactionTemplate transactions,
                             @Value("${welfare.allocation.chunk-size:500}") int chunkSize) {
        this.repository = repository;
        this.handler = handler;
        this.transactions = transactions;
        this.chunkSize = chunkSize;
    }

    void process(String batchId) {
        boolean more = true;
        while (more) {
            more = Boolean.TRUE.equals(transactions.execute(status -> {
                List<AllocationBatchRepository.PendingLine> chunk = repository.lockPendingLines(batchId, chunkSize);
                chunk.forEach(handler::apply);
                return chunk.size() == chunkSize;
            }));
        }
        transactions.executeWithoutResult(status -> {
            if (!repository.hasPendingLines(batchId)) {
                repository.markCompleted(batchId);
            }
        });
    }
}
