package com.example.welfare.rules;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import com.example.welfare.allocation.BenefitCategory;
import com.example.welfare.allocation.ReasonCode;
import org.junit.jupiter.api.Test;

/** Pure unit test: the cap arithmetic has no I/O, so it needs no container. */
class BenefitRuleEvaluatorTest {

    private final BenefitRule rule = new BenefitRule(7, 1_000_00,
            Map.of(BenefitCategory.MEAL, 400_00L, BenefitCategory.TRANSPORT, 300_00L));

    @Test
    void allowsAnAllocationThatFitsBothCaps() {
        assertThat(rule.evaluate(new Usage(200_00, 100_00), BenefitCategory.MEAL, 300_00).allowed()).isTrue();
    }

    @Test
    void exactlyReachingACapIsAllowed() {
        assertThat(rule.evaluate(new Usage(600_00, 0), BenefitCategory.MEAL, 400_00).allowed()).isTrue();
    }

    @Test
    void yearlyCapIsCheckedAcrossAllCategories() {
        Decision decision = rule.evaluate(new Usage(950_00, 0), BenefitCategory.TRANSPORT, 50_01);
        assertThat(decision.allowed()).isFalse();
        assertThat(decision.reasonCode()).isEqualTo(ReasonCode.YEARLY_CAP_EXCEEDED);
    }

    @Test
    void categoryCapIsCheckedForItsCategoryOnly() {
        Decision decision = rule.evaluate(new Usage(350_00, 350_00), BenefitCategory.MEAL, 50_01);
        assertThat(decision.reasonCode()).isEqualTo(ReasonCode.CATEGORY_CAP_EXCEEDED);
    }

    @Test
    void categoryWithoutACapIsLimitedOnlyByTheYearlyCap() {
        assertThat(rule.evaluate(new Usage(0, 0), BenefitCategory.WELLNESS, 1_000_00).allowed()).isTrue();
        assertThat(rule.evaluate(new Usage(0, 0), BenefitCategory.WELLNESS, 1_000_01).reasonCode())
                .isEqualTo(ReasonCode.YEARLY_CAP_EXCEEDED);
    }

    @Test
    void whenBothCapsAreExceededTheCategoryCapIsReported() {
        assertThat(rule.evaluate(new Usage(990_00, 390_00), BenefitCategory.MEAL, 20_00).reasonCode())
                .isEqualTo(ReasonCode.CATEGORY_CAP_EXCEEDED);
    }
}
