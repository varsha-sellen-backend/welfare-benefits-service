package com.example.welfare.rules;

import java.util.Map;

import com.example.welfare.allocation.BenefitCategory;
import com.example.welfare.allocation.ReasonCode;

/**
 * An immutable, versioned set of caps. The amounts are configurable examples, not tax rules.
 *
 * @param yearlyCapMinor maximum an employee can be allocated per benefit year, across all categories
 * @param categoryCaps   optional per-category maximum per benefit year; a category without an entry is
 *                       limited only by the yearly cap
 */
public record BenefitRule(int version, long yearlyCapMinor, Map<BenefitCategory, Long> categoryCaps) {

    public BenefitRule {
        categoryCaps = Map.copyOf(categoryCaps);
    }

    /** Pure function: no I/O, so the same inputs always give the same decision (shadow mode relies on it). */
    public Decision evaluate(Usage usage, BenefitCategory category, long amountMinor) {
        Long categoryCap = categoryCaps.get(category);
        if (categoryCap != null && usage.categoryTotalMinor() + amountMinor > categoryCap) {
            return Decision.reject(ReasonCode.CATEGORY_CAP_EXCEEDED);
        }
        if (usage.yearTotalMinor() + amountMinor > yearlyCapMinor) {
            return Decision.reject(ReasonCode.YEARLY_CAP_EXCEEDED);
        }
        return Decision.ALLOW;
    }
}
