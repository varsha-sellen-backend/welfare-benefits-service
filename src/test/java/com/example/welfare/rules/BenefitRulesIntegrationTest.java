package com.example.welfare.rules;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.example.welfare.IntegrationTest;
import com.example.welfare.TestData;
import com.example.welfare.allocation.AllocationBatchRequest;
import com.example.welfare.allocation.AllocationBatchService;
import com.example.welfare.allocation.AllocationLine;
import com.example.welfare.allocation.BatchSummary;
import com.example.welfare.allocation.BenefitCategory;
import com.example.welfare.allocation.LineStatus;
import com.example.welfare.allocation.ReasonCode;
import com.example.welfare.ledger.AccountType;
import com.example.welfare.ledger.LedgerService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

@IntegrationTest
class BenefitRulesIntegrationTest {

    @Autowired
    BenefitRuleService rules;

    @Autowired
    AllocationBatchService batches;

    @Autowired
    LedgerService ledger;

    @Autowired
    TestRestTemplate http;

    @Autowired
    TestData testData;

    int previousLiveVersion;
    UUID employer;

    @BeforeEach
    void strictRule() {
        previousLiveVersion = rules.liveRule().version();
        int version = rules.create(new BenefitRuleService.NewRule(500_00,
                Map.of(BenefitCategory.MEAL, 400_00L))).version();
        rules.activate(version);
        employer = testData.fundedEmployer(10_000_00);
    }

    @AfterEach
    void restoreRule() {
        rules.activate(previousLiveVersion);
    }

    @Test
    void lineOverTheYearlyCapIsRejectedWithAReasonCode() {
        UUID alice = testData.employeeOf(employer);
        BatchSummary summary = submit(
                new AllocationLine(alice, BenefitCategory.MEAL, 300_00),
                new AllocationLine(alice, BenefitCategory.TRANSPORT, 150_00),
                new AllocationLine(alice, BenefitCategory.WELLNESS, 100_00));

        assertThat(summary.lines()).extracting(l -> l.status()).containsExactly(
                LineStatus.APPLIED, LineStatus.APPLIED, LineStatus.REJECTED);
        assertThat(summary.lines().get(2).reasonCode()).isEqualTo(ReasonCode.YEARLY_CAP_EXCEEDED);
        assertThat(ledger.balanceOf(AccountType.EMPLOYEE_WALLET, alice)).isEqualTo(450_00);
    }

    @Test
    void lineOverTheCategoryCapIsRejectedWithAReasonCode() {
        UUID alice = testData.employeeOf(employer);
        BatchSummary summary = submit(
                new AllocationLine(alice, BenefitCategory.MEAL, 300_00),
                new AllocationLine(alice, BenefitCategory.MEAL, 150_00));

        assertThat(summary.lines().get(1).reasonCode()).isEqualTo(ReasonCode.CATEGORY_CAP_EXCEEDED);
        assertThat(ledger.balanceOf(AccountType.EMPLOYEE_WALLET, alice)).isEqualTo(300_00);
    }

    @Test
    void capsAccumulateAcrossBatches() {
        UUID alice = testData.employeeOf(employer);
        submit(new AllocationLine(alice, BenefitCategory.MEAL, 400_00));

        BatchSummary second = submit(new AllocationLine(alice, BenefitCategory.MEAL, 1));

        assertThat(second.lines().get(0).reasonCode()).isEqualTo(ReasonCode.CATEGORY_CAP_EXCEEDED);
    }

    @Test
    void aRejectedLineDoesNotUseUpTheCap() {
        UUID alice = testData.employeeOf(employer);
        BatchSummary summary = submit(
                new AllocationLine(alice, BenefitCategory.MEAL, 450_00),
                new AllocationLine(alice, BenefitCategory.MEAL, 400_00));

        assertThat(summary.lines()).extracting(l -> l.status())
                .containsExactly(LineStatus.REJECTED, LineStatus.APPLIED);
    }

    @Test
    void capsArePerEmployee() {
        UUID alice = testData.employeeOf(employer);
        UUID bob = testData.employeeOf(employer);
        BatchSummary summary = submit(
                new AllocationLine(alice, BenefitCategory.MEAL, 400_00),
                new AllocationLine(bob, BenefitCategory.MEAL, 400_00));

        assertThat(summary.applied()).isEqualTo(2);
    }

    @Test
    void rulesAreConfiguredOverHttpAndValidated() {
        var created = http.postForEntity("/benefit-rules",
                Map.of("yearlyCapMinor", 2_000_00, "categoryCaps", Map.of("MEAL", 800_00)), BenefitRule.class);
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(created.getBody().categoryCaps()).containsEntry(BenefitCategory.MEAL, 800_00L);

        var invalid = http.postForEntity("/benefit-rules",
                Map.of("yearlyCapMinor", -1, "categoryCaps", Map.of()), ProblemDetail.class);
        assertThat(invalid.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    private BatchSummary submit(AllocationLine... lines) {
        return batches.submit(new AllocationBatchRequest("batch-" + UUID.randomUUID(), employer, List.of(lines)));
    }
}
