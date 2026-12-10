package com.example.welfare.allocation;

import java.util.stream.Collectors;

import com.example.welfare.observability.WelfareMetrics;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.repository.JobExecutionAlreadyRunningException;
import org.springframework.batch.core.repository.JobInstanceAlreadyCompleteException;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Runs (or restarts) the allocation job for a batch and marks the batch COMPLETED when no line is pending. */
@Component
class AllocationJobLauncher {

    private final JobLauncher launcher;
    private final Job allocationJob;
    private final AllocationBatchRepository repository;
    private final TransactionTemplate transactions;
    private final WelfareMetrics metrics;

    AllocationJobLauncher(JobLauncher launcher, Job allocationJob, AllocationBatchRepository repository,
                          TransactionTemplate transactions, WelfareMetrics metrics) {
        this.launcher = launcher;
        this.allocationJob = allocationJob;
        this.repository = repository;
        this.transactions = transactions;
        this.metrics = metrics;
    }

    void process(String batchId) {
        JobParameters parameters = new JobParametersBuilder().addString("batchId", batchId).toJobParameters();
        try {
            JobExecution execution = launcher.run(allocationJob, parameters);
            if (execution.getStatus() != org.springframework.batch.core.BatchStatus.COMPLETED) {
                String causes = execution.getAllFailureExceptions().stream()
                        .map(NestedExceptionUtils::getMostSpecificCause)
                        .map(e -> e.getClass().getSimpleName() + ": " + e.getMessage())
                        .collect(Collectors.joining("; "));
                metrics.batchFinished("failed");
                throw new BatchProcessingException(batchId, execution.getStatus().name(), causes);
            }
        } catch (JobInstanceAlreadyCompleteException e) {
            // the job finished earlier but the batch was not marked yet; fall through and mark it
        } catch (JobExecutionAlreadyRunningException e) {
            throw new BatchInProgressException(batchId);
        } catch (BatchProcessingException e) {
            throw e;
        } catch (Exception e) {
            throw new BatchProcessingException(batchId, "NOT_STARTED", e.getMessage());
        }
        transactions.executeWithoutResult(status -> {
            if (!repository.hasPendingLines(batchId)) {
                repository.markCompleted(batchId);
            }
        });
        metrics.batchFinished("completed");
    }
}
