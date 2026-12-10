package com.example.welfare.allocation;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.example.welfare.IntegrationTest;
import com.example.welfare.TestData;
import com.example.welfare.ledger.AccountType;
import com.example.welfare.ledger.LedgerService;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.core.explore.JobExplorer;
import org.springframework.beans.factory.annotation.Autowired;

@IntegrationTest
class AllocationJobTest {

    @Autowired
    AllocationBatchService batches;

    @Autowired
    JobExplorer jobs;

    @Autowired
    LedgerService ledger;

    @Autowired
    TestData testData;

    @Test
    void aBatchRunsAsASpringBatchJobInChunks() {
        UUID employer = testData.fundedEmployer(100_000_00);
        List<UUID> employees = testData.employeesOf(employer, 1_200);
        List<AllocationLine> lines = new ArrayList<>();
        employees.forEach(e -> lines.add(new AllocationLine(e, BenefitCategory.MEAL, 10_00)));
        String batchId = "batch-" + UUID.randomUUID();

        BatchSummary summary = batches.submit(new AllocationBatchRequest(batchId, employer, lines));

        assertThat(summary.applied()).isEqualTo(1_200);
        List<JobExecution> executions = executionsFor(batchId);
        assertThat(executions).singleElement().satisfies(execution -> {
            assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
            StepExecution step = execution.getStepExecutions().iterator().next();
            assertThat(step.getWriteCount()).isEqualTo(1_200);
            assertThat(step.getCommitCount()).isEqualTo(3); // chunk size 500: 500 + 500 + 200
        });
        assertThat(ledger.balanceOf(AccountType.EMPLOYER_FUNDING, employer)).isEqualTo(100_000_00 - 1_200 * 10_00);
    }

    @Test
    void resubmittingACompletedBatchDoesNotStartAnotherJob() {
        UUID employer = testData.fundedEmployer(1_000_00);
        String batchId = "batch-" + UUID.randomUUID();
        var request = new AllocationBatchRequest(batchId, employer,
                List.of(new AllocationLine(testData.employeeOf(employer), BenefitCategory.MEAL, 10_00)));

        batches.submit(request);
        batches.submit(request);

        assertThat(executionsFor(batchId)).hasSize(1);
    }

    private List<JobExecution> executionsFor(String batchId) {
        return jobs.getJobInstances(AllocationJobConfig.JOB_NAME, 0, 10_000).stream()
                .flatMap(instance -> jobs.getJobExecutions(instance).stream())
                .filter(e -> batchId.equals(e.getJobParameters().getString("batchId")))
                .toList();
    }
}
