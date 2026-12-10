package com.example.welfare.allocation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;

import com.example.welfare.IntegrationTest;
import com.example.welfare.TestData;
import com.example.welfare.ledger.AccountType;
import com.example.welfare.ledger.LedgerService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;

@IntegrationTest
class AllocationBatchIdempotencyTest {

    @Autowired
    AllocationBatchService batches;

    @Autowired
    LedgerService ledger;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    TestRestTemplate http;

    @Autowired
    TestData testData;

    @Test
    void submittedBatchCreditsEveryWallet() {
        UUID employer = fundedEmployer(1_000_00);
        UUID alice = testData.employeeOf(employer);
        UUID bob = testData.employeeOf(employer);

        BatchSummary summary = batches.submit(new AllocationBatchRequest("batch-" + UUID.randomUUID(), employer, List.of(
                new AllocationLine(alice, BenefitCategory.MEAL, 100_00),
                new AllocationLine(bob, BenefitCategory.TRANSPORT, 50_00),
                new AllocationLine(alice, BenefitCategory.WELLNESS, 25_00))));

        assertThat(summary.status()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(summary.applied()).isEqualTo(3);
        assertThat(ledger.balanceOf(AccountType.EMPLOYEE_WALLET, alice)).isEqualTo(125_00);
        assertThat(ledger.balanceOf(AccountType.EMPLOYEE_WALLET, bob)).isEqualTo(50_00);
        assertThat(ledger.balanceOf(AccountType.EMPLOYER_FUNDING, employer)).isEqualTo(825_00);
    }

    @Test
    void resubmittingTheSameBatchIdNeverAppliesTwice() {
        UUID employer = fundedEmployer(1_000_00);
        UUID alice = testData.employeeOf(employer);
        String batchId = "batch-" + UUID.randomUUID();
        var request = new AllocationBatchRequest(batchId, employer,
                List.of(new AllocationLine(alice, BenefitCategory.MEAL, 100_00)));

        BatchSummary first = batches.submit(request);
        BatchSummary second = batches.submit(request);

        assertThat(second).isEqualTo(first);
        assertThat(ledger.balanceOf(AccountType.EMPLOYEE_WALLET, alice)).isEqualTo(100_00);
        assertThat(jdbc.sql("select count(*) from journal_transactions where reference like :ref")
                .param("ref", "alloc:" + batchId + ":%").query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void resubmittingOverHttpReturnsTheOriginalResult() {
        UUID employer = fundedEmployer(1_000_00);
        UUID alice = testData.employeeOf(employer);
        String batchId = "batch-" + UUID.randomUUID();
        var body = new AllocationBatchController.SubmitBatch(batchId,
                List.of(new AllocationLine(alice, BenefitCategory.MEAL, 40_00)));
        String url = "/employers/" + employer + "/allocation-batches";

        var first = http.postForEntity(url, body, BatchSummary.class);
        var second = http.postForEntity(url, body, BatchSummary.class);

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(second.getBody()).isEqualTo(first.getBody());
        assertThat(ledger.balanceOf(AccountType.EMPLOYEE_WALLET, alice)).isEqualTo(40_00);
    }

    @Test
    void sameBatchIdWithDifferentContentIsAConflict() {
        UUID employer = fundedEmployer(1_000_00);
        String batchId = "batch-" + UUID.randomUUID();
        batches.submit(new AllocationBatchRequest(batchId, employer,
                List.of(new AllocationLine(UUID.randomUUID(), BenefitCategory.MEAL, 10_00))));

        assertThatThrownBy(() -> batches.submit(new AllocationBatchRequest(batchId, employer,
                List.of(new AllocationLine(UUID.randomUUID(), BenefitCategory.MEAL, 99_00)))))
                .isInstanceOf(BatchConflictException.class);
    }

    @Test
    void lineThatWouldOverdrawFundingIsRejectedAndTheRestApplied() {
        UUID employer = fundedEmployer(100_00);
        UUID alice = testData.employeeOf(employer);
        UUID bob = testData.employeeOf(employer);

        BatchSummary summary = batches.submit(new AllocationBatchRequest("batch-" + UUID.randomUUID(), employer, List.of(
                new AllocationLine(alice, BenefitCategory.MEAL, 80_00),
                new AllocationLine(bob, BenefitCategory.MEAL, 30_00))));

        assertThat(summary.applied()).isEqualTo(1);
        assertThat(summary.rejected()).isEqualTo(1);
        assertThat(summary.lines().get(1).reasonCode()).isEqualTo(ReasonCode.INSUFFICIENT_FUNDS);
        assertThat(ledger.balanceOf(AccountType.EMPLOYEE_WALLET, bob)).isZero();
        assertThat(ledger.sumOfAllBalances()).isZero();
    }

    private UUID fundedEmployer(long amountMinor) {
        return testData.fundedEmployer(amountMinor);
    }
}
