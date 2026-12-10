package com.example.welfare.allocation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import com.example.welfare.IntegrationTest;
import com.example.welfare.TestData;
import com.example.welfare.ledger.AccountType;
import com.example.welfare.ledger.LedgerService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * Fault injection, not a database mock: the real ledger runs against PostgreSQL, and the spy only
 * throws once, on a chosen call, to simulate the process dying in the middle of a chunk.
 */
@IntegrationTest
@TestPropertySource(properties = "welfare.allocation.chunk-size=5")
class AllocationBatchResumeTest {

    @MockitoSpyBean
    LedgerService ledger;

    @Autowired
    AllocationBatchService batches;

    @Autowired
    TestData testData;

    @Autowired
    org.springframework.jdbc.core.simple.JdbcClient jdbc;

    @Test
    void batchInterruptedHalfwayResumesToTheSameFinalResultAsAnUninterruptedRun() {
        List<Long> amounts = List.of(10_00L, 20_00L, 30_00L, 40_00L, 50_00L, 60_00L, 70_00L,
                80_00L, 90_00L, 100_00L, 110_00L, 120_00L);

        Run reference = newRun(amounts);
        BatchSummary uninterrupted = batches.submit(reference.request());

        Run interrupted = newRun(amounts);
        AtomicInteger calls = new AtomicInteger();
        doAnswer(invocation -> {
            if (calls.incrementAndGet() == 8) {
                throw new IllegalStateException("simulated crash in chunk 2");
            }
            return invocation.callRealMethod();
        }).when(ledger).tryAllocate(any(), any(), anyLong(), anyString());

        assertThatThrownBy(() -> batches.submit(interrupted.request()))
                .hasMessageContaining("simulated crash in chunk 2");
        // chunk 1 (5 lines) committed, chunk 2 rolled back as a whole
        assertThat(batches.summary(interrupted.request().batchId()).applied()).isEqualTo(5);
        assertThat(batches.summary(interrupted.request().batchId()).status()).isEqualTo(BatchStatus.PROCESSING);
        // the outbox row commits with its line, so the rolled-back chunk left no events behind
        assertThat(jdbc.sql("select count(*) from outbox_events where payload->>'batchId' = :b")
                .param("b", interrupted.request().batchId()).query(Long.class).single()).isEqualTo(5);

        BatchSummary resumed = batches.submit(interrupted.request());

        assertThat(resumed.status()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(resumed.applied()).isEqualTo(uninterrupted.applied());
        assertThat(resumed.rejected()).isEqualTo(uninterrupted.rejected());
        for (int i = 0; i < amounts.size(); i++) {
            assertThat(ledger.balanceOf(AccountType.EMPLOYEE_WALLET, interrupted.employees().get(i)))
                    .isEqualTo(ledger.balanceOf(AccountType.EMPLOYEE_WALLET, reference.employees().get(i)));
        }
        assertThat(ledger.balanceOf(AccountType.EMPLOYER_FUNDING, interrupted.employer()))
                .isEqualTo(ledger.balanceOf(AccountType.EMPLOYER_FUNDING, reference.employer()));
        assertThat(ledger.sumOfAllBalances()).isZero();
    }

    record Run(UUID employer, List<UUID> employees, AllocationBatchRequest request) {
    }

    private Run newRun(List<Long> amounts) {
        UUID employer = testData.activeEmployer();
        // enough for most lines but not all, so the run also contains rejections
        ledger.fundEmployer(employer, 500_00, "fund-" + employer);
        List<UUID> employees = new ArrayList<>();
        List<AllocationLine> lines = new ArrayList<>();
        for (long amount : amounts) {
            UUID employee = testData.employeeOf(employer);
            employees.add(employee);
            lines.add(new AllocationLine(employee, BenefitCategory.MEAL, amount));
        }
        return new Run(employer, employees, new AllocationBatchRequest("batch-" + UUID.randomUUID(), employer, lines));
    }
}
