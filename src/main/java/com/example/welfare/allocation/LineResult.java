package com.example.welfare.allocation;

import java.util.UUID;

public record LineResult(
        int lineNo,
        UUID employeeId,
        BenefitCategory category,
        long amountMinor,
        LineStatus status,
        ReasonCode reasonCode) {
}
