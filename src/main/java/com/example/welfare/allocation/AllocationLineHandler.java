package com.example.welfare.allocation;

import com.example.welfare.ledger.LedgerService;
import com.example.welfare.ledger.PostResult;
import org.springframework.stereotype.Component;

/** Applies one allocation line inside the caller's transaction and records its outcome. */
@Component
class AllocationLineHandler {

    private final LedgerService ledger;
    private final AllocationBatchRepository repository;

    AllocationLineHandler(LedgerService ledger, AllocationBatchRepository repository) {
        this.ledger = ledger;
        this.repository = repository;
    }

    /** Ledger reference for a line. Unique per line, so re-applying a line is a no-op in the ledger. */
    static String reference(String batchId, int lineNo) {
        return "alloc:" + batchId + ":" + lineNo;
    }

    void apply(AllocationBatchRepository.PendingLine line) {
        PostResult result = ledger.tryAllocate(line.employerId(), line.employeeId(), line.amountMinor(),
                reference(line.batchId(), line.lineNo()));
        if (result.isApplied()) {
            repository.markLine(line.batchId(), line.lineNo(), LineStatus.APPLIED, null);
        } else {
            repository.markLine(line.batchId(), line.lineNo(), LineStatus.REJECTED, ReasonCode.INSUFFICIENT_FUNDS);
        }
    }
}
