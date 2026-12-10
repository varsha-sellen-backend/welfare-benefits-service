package com.example.welfare.allocation;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/** One allocation in a batch. Amounts are integer minor units. */
public record AllocationLine(
        @NotNull UUID employeeId,
        @NotNull BenefitCategory category,
        @Positive long amountMinor) {
}
