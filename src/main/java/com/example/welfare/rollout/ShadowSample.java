package com.example.welfare.rollout;

import java.util.UUID;

import com.example.welfare.allocation.BenefitCategory;
import com.example.welfare.allocation.ReasonCode;

public record ShadowSample(String batchId, int lineNo, UUID employerId, UUID employeeId, BenefitCategory category,
                           long amountMinor, DifferenceKind kind, ReasonCode liveReason, ReasonCode candidateReason) {
}
