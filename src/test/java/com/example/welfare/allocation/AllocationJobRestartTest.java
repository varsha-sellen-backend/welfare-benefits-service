package com.example.welfare.allocation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import com.example.welfare.IntegrationTest;
import com.example.welfare.TestData;
import com.example.welfare.ledger.AccountType;
import com.example.welfare.ledger.LedgerService;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.explore.JobExplorer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/** Restart at a larger scale: a job that dies in chunk 5 restarts as the same job instance. */
@IntegrationTest
@TestPropertySource(properties = "welfare.allocation.chunk-size=100")
class AllocationJobRestartTest {

    @MockitoSpyBean
    LedgerService ledger;

    @Autowired
    AllocationBatchService batches;

    @Autowired
    JobExplorer jobs;

    @Autowired
    TestData testData;

    @Test
    void aFailedJobRestartsFromTheLastCommittedChunk() {
        UUID employer = testData.fundedEmployer(10_000_00);
        List<UUID> employees = testData.employeesOf(employer, 1_000);
        List<AllocationLine> lines = new ArrayList<>();
        for (int i = 0; i < employees.size(); i++) {
            lines.add(new AllocationLine(employees.get(i), BenefitCategory.MEAL, 1_00 + i));
        }
        var request = new AllocationBatchRequest("batch-" + UUID.randomUUID(), employer, lines);
        AtomicInteger calls = new AtomicInteger();
        doAnswer(invocation -> {
            if (calls.incrementAndGet() == 450) {
                throw new IllegalStateException("simulated crash at line 450");
            }
            return invocation.callRealMethod();
        }).when(ledger).tryAllocate(any(), any(), anyLong(), anyString());

        assertThatThrownBy(() -> batches.submit(request)).hasMessageContaining("simulated crash at line 450");
        assertThat(batches.summary(request.batchId()).applied()).isEqualTo(400);

        BatchSummary resumed = batches.submit(request);

        assertThat(resumed.status()).isEqualTo(com.example.welfare.allocation.BatchStatus.COMPLETED);
        assertThat(resumed.applied()).isEqualTo(1_000);
        long expectedTotal = lines.stream().mapToLong(AllocationLine::amountMinor).sum();
        assertThat(ledger.balanceOf(AccountType.EMPLOYER_FUNDING, employer)).isEqualTo(10_000_00 - expectedTotal);
        assertThat(ledger.sumOfAllBalances()).isZero();

        List<JobExecution> executions = jobs.getJobInstances(AllocationJobConfig.JOB_NAME, 0, 10_000).stream()
                .flatMap(instance -> jobs.getJobExecutions(instance).stream())
                .filter(e -> request.batchId().equals(e.getJobParameters().getString("batchId")))
                .sorted(Comparator.comparing(JobExecution::getId))
                .toList();
        assertThat(executions).extracting(JobExecution::getStatus)
                .containsExactly(BatchStatus.FAILED, BatchStatus.COMPLETED);
        assertThat(executions.get(0).getJobInstance().getInstanceId())
                .isEqualTo(executions.get(1).getJobInstance().getInstanceId());
        // the restart only wrote what the failed run had not committed
        assertThat(executions.get(1).getStepExecutions().iterator().next().getWriteCount()).isEqualTo(600);
    }
}
