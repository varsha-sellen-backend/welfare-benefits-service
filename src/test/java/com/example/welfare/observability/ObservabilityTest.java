package com.example.welfare.observability;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.example.welfare.IntegrationTest;
import com.example.welfare.TestData;
import com.example.welfare.allocation.AllocationBatchRequest;
import com.example.welfare.allocation.AllocationBatchService;
import com.example.welfare.allocation.AllocationLine;
import com.example.welfare.allocation.BenefitCategory;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;

@IntegrationTest
@AutoConfigureObservability // Spring tests turn metrics export off unless asked
@ExtendWith(OutputCaptureExtension.class)
class ObservabilityTest {

    @Autowired
    AllocationBatchService batches;

    @Autowired
    MeterRegistry metrics;

    @Autowired
    TestData testData;

    @Autowired
    TestRestTemplate http;

    @Test
    void batchesChunksAndRejectionsAreMeasured() {
        double rejectedBefore = counter("welfare.allocation.lines", "outcome", "rejected", "reason", "INSUFFICIENT_FUNDS");
        double appliedBefore = counter("welfare.allocation.lines", "outcome", "applied", "reason", "none");
        double completedBefore = counter("welfare.allocation.batches", "outcome", "completed");
        long chunksBefore = chunkCount();

        submitBatchWithOneRejection();

        assertThat(counter("welfare.allocation.lines", "outcome", "rejected", "reason", "INSUFFICIENT_FUNDS"))
                .isEqualTo(rejectedBefore + 1);
        assertThat(counter("welfare.allocation.lines", "outcome", "applied", "reason", "none"))
                .isEqualTo(appliedBefore + 1);
        assertThat(counter("welfare.allocation.batches", "outcome", "completed")).isEqualTo(completedBefore + 1);
        assertThat(chunkCount()).isGreaterThan(chunksBefore);
    }

    @Test
    void metricsAreExposedForPrometheus() {
        submitBatchWithOneRejection();

        String scrape = http.getForObject("/actuator/prometheus", String.class);

        assertThat(scrape).contains("welfare_allocation_chunk_seconds_count");
        assertThat(scrape).contains("welfare_allocation_lines_total{");
        assertThat(scrape).contains("welfare_allocation_batches_total{");
        assertThat(scrape).contains("welfare_outbox_pending");
    }

    @Test
    @SuppressWarnings("unchecked")
    void healthReportsDatabaseOutboxAndReconciliation() {
        var response = http.getForEntity("/actuator/health", Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        Map<String, Object> components = (Map<String, Object>) response.getBody().get("components");
        assertThat(components).containsKeys("db", "outbox", "reconciliation", "livenessState", "readinessState");
    }

    @Test
    void everyLogLineWrittenWhileABatchRunsCarriesItsBatchId(CapturedOutput output) {
        String batchId = submitBatchWithOneRejection();

        List<String> batchLines = output.getAll().lines()
                .filter(line -> line.contains(batchId) || line.contains("allocationJob") || line.contains("c.e.w.allocation"))
                .toList();

        assertThat(batchLines).hasSizeGreaterThanOrEqualTo(3); // submitted, job launched, finished
        assertThat(batchLines).allSatisfy(line -> assertThat(line).contains("[batchId=" + batchId + "]"));
        assertThat(output.getAll()).contains("Allocation batch finished");
    }

    private String submitBatchWithOneRejection() {
        UUID employer = testData.fundedEmployer(50_00);
        String batchId = "obs-" + UUID.randomUUID();
        batches.submit(new AllocationBatchRequest(batchId, employer, List.of(
                new AllocationLine(testData.employeeOf(employer), BenefitCategory.MEAL, 40_00),
                new AllocationLine(testData.employeeOf(employer), BenefitCategory.MEAL, 40_00))));
        return batchId;
    }

    private double counter(String name, String... tags) {
        var counter = metrics.find(name).tags(tags).counter();
        return counter == null ? 0 : counter.count();
    }

    private long chunkCount() {
        var timer = metrics.find("welfare.allocation.chunk").timer();
        return timer == null ? 0 : timer.count();
    }
}
