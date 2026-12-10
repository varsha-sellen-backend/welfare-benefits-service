package com.example.welfare.allocation;

import java.util.List;

import com.example.welfare.common.NotFoundException;
import com.example.welfare.employer.EmployerService;
import com.example.welfare.rollout.RolloutService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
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

    private static final Logger log = LoggerFactory.getLogger(AllocationBatchService.class);

    private final AllocationBatchRepository repository;
    private final AllocationJobLauncher processor;
    private final TransactionTemplate transactions;
    private final RolloutService rollouts;
    private final EmployerService employers;

    public AllocationBatchService(AllocationBatchRepository repository, AllocationJobLauncher processor,
                                  TransactionTemplate transactions, RolloutService rollouts,
                                  EmployerService employers) {
        this.repository = repository;
        this.processor = processor;
        this.transactions = transactions;
        this.rollouts = rollouts;
        this.employers = employers;
    }

    public BatchSummary submit(AllocationBatchRequest request) {
        try (var ignored = MDC.putCloseable("batchId", request.batchId())) {
            log.info("Allocation batch submitted: {} lines for employer {}", request.lines().size(),
                    request.employerId());
            BatchSummary summary = submitInContext(request);
            log.info("Allocation batch finished: status={}, applied={}, rejected={}", summary.status(),
                    summary.applied(), summary.rejected());
            return summary;
        }
    }

    private BatchSummary submitInContext(AllocationBatchRequest request) {
        employers.requireActive(request.employerId());
        transactions.executeWithoutResult(status -> {
            // The rule plan (live or rollout candidate, plus any shadow candidate) is fixed when the batch is
            // stored, so a resumed batch is judged by the same rules even if the rollout changed meanwhile.
            if (!repository.insertBatch(request, rollouts.planFor(request.employerId()))) {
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
