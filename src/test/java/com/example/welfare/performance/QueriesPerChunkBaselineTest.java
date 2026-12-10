package com.example.welfare.performance;

import static org.assertj.core.api.Assertions.assertThat;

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
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;

/**
 * Criterion 11 baseline: SQL round trips per chunk for the allocation job, measured, not estimated.
 * Run with {@code mvn test -Pperformance}. Two chunk sizes show whether the count grows with chunk size.
 */
@Tag("performance")
abstract class QueriesPerChunkBaselineTest {

    private static final int LINES = 2_000;

    @Autowired
    AllocationBatchService batches;

    @Autowired
    TestData testData;

    @Autowired
    QueryCounter queries;

    @Value("${welfare.allocation.chunk-size}")
    int chunkSize;

    @Test
    void countQueriesPerChunk() {
        UUID employer = testData.fundedEmployer(LINES * 10_00L);
        List<UUID> employees = testData.employeesOf(employer, LINES);
        List<AllocationLine> lines = new ArrayList<>(LINES);
        BenefitCategory[] categories = {BenefitCategory.MEAL, BenefitCategory.TRANSPORT, BenefitCategory.WELLNESS};
        for (int i = 0; i < LINES; i++) {
            lines.add(new AllocationLine(employees.get(i), categories[i % categories.length], 10_00));
        }

        queries.reset();
        BatchSummary summary = batches.submit(new AllocationBatchRequest("count-" + UUID.randomUUID(), employer, lines));

        assertThat(summary.status()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(summary.applied()).isEqualTo(LINES);
        int chunks = LINES / chunkSize;
        System.out.printf("QUERIES: chunk size %d, %d lines, %d chunks, %d SQL round trips in submit, "
                        + "%.1f per chunk, %.2f per line%n",
                chunkSize, LINES, chunks, queries.total(), (double) queries.total() / chunks,
                (double) queries.total() / LINES);
        queries.byStatement().forEach((sql, n) -> System.out.printf("QUERIES:   %7d  %s%n", n, sql));
    }

    @IntegrationTest
    @Import(QueryCounter.class)
    @TestPropertySource(properties = "welfare.allocation.chunk-size=500")
    static class ChunkSize500 extends QueriesPerChunkBaselineTest {
    }

    @IntegrationTest
    @Import(QueryCounter.class)
    @TestPropertySource(properties = "welfare.allocation.chunk-size=100")
    static class ChunkSize100 extends QueriesPerChunkBaselineTest {
    }
}
