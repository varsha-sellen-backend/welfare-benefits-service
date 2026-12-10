package com.example.welfare.allocation;

import java.util.List;

import com.example.welfare.common.NotFoundException;
import com.example.welfare.rules.BenefitRuleService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Entry point for allocation batches. Submitting is idempotent on the batch id:
 * <ul>
 *   <li>new id: the batch is stored and processed;</li>
 *   <li>same id, same content, completed: the stored result is returned and nothing is applied again;</li>
 *   <li>same id, same content, not completed (for example after a crash): processing resumes;</li>
 *   <li>same id, different content: {@link BatchConflictException}.</li>
 * </ul>
 */
@Service
public class AllocationBatchService {

    private final AllocationBatchRepository repository;
    private final AllocationBatchProcessor processor;
    private final TransactionTemplate transactions;
    private final BenefitRuleService rules;

    public AllocationBatchService(AllocationBatchRepository repository, AllocationBatchProcessor processor,
                                  TransactionTemplate transactions, BenefitRuleService rules) {
        this.repository = repository;
        this.processor = processor;
        this.transactions = transactions;
        this.rules = rules;
    }

    public BatchSummary submit(AllocationBatchRequest request) {
        transactions.executeWithoutResult(status -> {
            // The rule version is fixed when the batch is stored, so a resumed batch is judged by the same rule.
            int ruleVersion = rules.liveRule().version();
            if (!repository.insertBatch(request, ruleVersion)) {
                var existing = repository.findBatch(request.batchId()).orElseThrow();
                if (!existing.contentHash().equals(request.contentHash())) {
                    throw new BatchConflictException(request.batchId());
                }
            }
        });
        if (repository.findBatch(request.batchId()).orElseThrow().status() != BatchStatus.COMPLETED) {
            processor.process(request.batchId());
        }
        return summary(request.batchId());
    }

    public BatchSummary summary(String batchId) {
        var batch = repository.findBatch(batchId)
                .orElseThrow(() -> new NotFoundException("Batch " + batchId + " not found"));
        List<LineResult> lines = repository.lines(batchId);
        int applied = (int) lines.stream().filter(l -> l.status() == LineStatus.APPLIED).count();
        int rejected = (int) lines.stream().filter(l -> l.status() == LineStatus.REJECTED).count();
        return new BatchSummary(batchId, batch.employerId(), batch.status(), lines.size(), applied, rejected, lines);
    }
}
