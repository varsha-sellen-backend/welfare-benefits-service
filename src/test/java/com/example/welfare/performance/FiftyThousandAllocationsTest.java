package com.example.welfare.performance;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.example.welfare.IntegrationTest;
import com.example.welfare.TestData;
import com.example.welfare.allocation.AllocationBatchRequest;
import com.example.welfare.allocation.AllocationBatchService;
import com.example.welfare.allocation.AllocationLine;
import com.example.welfare.allocation.BatchStatus;
import com.example.welfare.allocation.BatchSummary;
import com.example.welfare.allocation.BenefitCategory;
import com.example.welfare.ledger.AccountType;
import com.example.welfare.ledger.LedgerService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Criterion 5. Runs only with {@code mvn verify -Pperformance}, because it takes minutes. The throughput
 * line it prints is the only source for any throughput number quoted about this project.
 */
@Tag("performance")
@IntegrationTest
class FiftyThousandAllocationsTest {

    private static final int LINES = 50_000;

    @Autowired
    AllocationBatchService batches;

    @Autowired
    LedgerService ledger;

    @Autowired
    TestData testData;

    @Test
    void fiftyThousandAllocationsAreProcessedInChunks() {
        UUID employer = testData.fundedEmployer(LINES * 10_00L);
        List<UUID> employees = testData.employeesOf(employer, LINES);
        List<AllocationLine> lines = new ArrayList<>(LINES);
        BenefitCategory[] categories = {BenefitCategory.MEAL, BenefitCategory.TRANSPORT, BenefitCategory.WELLNESS};
        for (int i = 0; i < LINES; i++) {
            lines.add(new AllocationLine(employees.get(i), categories[i % categories.length], 10_00));
        }

        long start = System.nanoTime();
        BatchSummary summary = batches.submit(new AllocationBatchRequest("perf-" + UUID.randomUUID(), employer, lines));
        Duration elapsed = Duration.ofNanos(System.nanoTime() - start);

        assertThat(summary.status()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(summary.applied()).isEqualTo(LINES);
        assertThat(ledger.balanceOf(AccountType.EMPLOYER_FUNDING, employer)).isZero();
        assertThat(ledger.sumOfAllBalances()).isZero();

        double perSecond = LINES / (elapsed.toMillis() / 1000.0);
        System.out.printf("MEASURED: %d allocation lines in %d ms = %.0f lines/s (chunk size %s, %d CPUs)%n",
                LINES, elapsed.toMillis(), perSecond, System.getProperty("welfare.allocation.chunk-size", "500"),
                Runtime.getRuntime().availableProcessors());
    }
}
