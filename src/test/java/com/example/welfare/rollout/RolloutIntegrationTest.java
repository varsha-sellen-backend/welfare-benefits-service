package com.example.welfare.rollout;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Stream;

import com.example.welfare.IntegrationTest;
import com.example.welfare.TestData;
import com.example.welfare.allocation.AllocationBatchRequest;
import com.example.welfare.allocation.AllocationBatchService;
import com.example.welfare.allocation.AllocationLine;
import com.example.welfare.allocation.BatchSummary;
import com.example.welfare.allocation.BenefitCategory;
import com.example.welfare.allocation.LineStatus;
import com.example.welfare.allocation.ReasonCode;
import com.example.welfare.ledger.LedgerService;
import com.example.welfare.rules.BenefitRuleService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;

@IntegrationTest
class RolloutIntegrationTest {

    @Autowired
    RolloutService rollouts;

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

    int candidateVersion;

    @BeforeEach
    void candidateRuleWithASmallMealCap() {
        candidateVersion = rules.create(new BenefitRuleService.NewRule(3_000_00,
                Map.of(BenefitCategory.MEAL, 10_00L))).version();
    }

    @AfterEach
    void endRollout() {
        rollouts.active().ifPresent(r -> rollouts.end(r.id()));
    }

    @Test
    void candidateRuleAppliesOnlyToEmployersInsideThePercentage() {
        Rollout rollout = rollouts.start(new RolloutService.NewRollout(candidateVersion, 50, RolloutMode.ROLLOUT));
        UUID inside = employerWhere(e -> Bucketing.included(rollout.salt(), e, 50));
        UUID outside = employerWhere(e -> !Bucketing.included(rollout.salt(), e, 50));

        BatchSummary insideResult = mealBatch(inside, 50_00);
        BatchSummary outsideResult = mealBatch(outside, 50_00);

        assertThat(insideResult.lines().get(0).reasonCode()).isEqualTo(ReasonCode.CATEGORY_CAP_EXCEEDED);
        assertThat(outsideResult.lines().get(0).status()).isEqualTo(LineStatus.APPLIED);
    }

    @Test
    void raisingThePercentageKeepsEveryEmployerAlreadyIncluded() {
        Rollout rollout = rollouts.start(new RolloutService.NewRollout(candidateVersion, 10, RolloutMode.ROLLOUT));
        List<UUID> employers = Stream.generate(UUID::randomUUID).limit(500).toList();
        List<UUID> before = employers.stream().filter(e -> rollouts.usesCandidate(e)).toList();

        rollouts.changePercentage(rollout.id(), 40);
        List<UUID> after = employers.stream().filter(e -> rollouts.usesCandidate(e)).toList();

        assertThat(before).isNotEmpty();
        assertThat(after).containsAll(before);
        assertThat(after.size()).isGreaterThan(before.size());
    }

    @Test
    void shadowModeAppliesTheLiveRuleAndReportsWhereTheCandidateDiffers() {
        Rollout rollout = rollouts.start(new RolloutService.NewRollout(candidateVersion, 100, RolloutMode.SHADOW));
        UUID employer = fundedEmployer();
        UUID alice = testData.employeeOf(employer);
        UUID bob = testData.employeeOf(employer);

        BatchSummary summary = batches.submit(new AllocationBatchRequest("batch-" + UUID.randomUUID(), employer, List.of(
                new AllocationLine(alice, BenefitCategory.MEAL, 50_00),   // live allows, candidate rejects
                new AllocationLine(bob, BenefitCategory.MEAL, 5_00))));   // both allow

        assertThat(summary.applied()).isEqualTo(2);
        ShadowReport report = rollouts.shadowReport(rollout.id());
        assertThat(report.linesCompared()).isEqualTo(2);
        assertThat(report.differences()).isEqualTo(1);
        assertThat(report.byKind()).containsEntry(DifferenceKind.LIVE_ALLOWS_CANDIDATE_REJECTS, 1L);
        assertThat(report.samples()).singleElement().satisfies(sample -> {
            assertThat(sample.employeeId()).isEqualTo(alice);
            assertThat(sample.candidateReason()).isEqualTo(ReasonCode.CATEGORY_CAP_EXCEEDED);
        });
    }

    @Test
    void shadowModeSkipsEmployersOutsideThePercentage() {
        Rollout rollout = rollouts.start(new RolloutService.NewRollout(candidateVersion, 30, RolloutMode.SHADOW));
        UUID outside = employerWhere(e -> !Bucketing.included(rollout.salt(), e, 30));

        mealBatch(outside, 50_00);

        assertThat(rollouts.shadowReport(rollout.id()).linesCompared()).isZero();
    }

    @Test
    void onlyOneRolloutCanBeActiveAndItIsManagedOverHttp() {
        var created = http.postForEntity("/rollouts",
                Map.of("candidateVersion", candidateVersion, "percentage", 20, "mode", "ROLLOUT"), Rollout.class);
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);

        var second = http.postForEntity("/rollouts",
                Map.of("candidateVersion", candidateVersion, "percentage", 20, "mode", "ROLLOUT"), String.class);
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        var invalid = http.postForEntity("/rollouts/" + created.getBody().id() + "/percentage",
                Map.of("percentage", 101), String.class);
        assertThat(invalid.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    private BatchSummary mealBatch(UUID employer, long amount) {
        ledger.fundEmployer(employer, 1_000_00, "fund-" + employer);
        return batches.submit(new AllocationBatchRequest("batch-" + UUID.randomUUID(), employer,
                List.of(new AllocationLine(testData.employeeOf(employer), BenefitCategory.MEAL, amount))));
    }

    private UUID fundedEmployer() {
        return testData.fundedEmployer(1_000_00);
    }

    /** Registers employers until one lands on the wanted side of the bucket boundary. */
    private UUID employerWhere(Predicate<UUID> condition) {
        return Stream.generate(testData::activeEmployer).filter(condition).findFirst().orElseThrow();
    }
}
