package com.example.welfare.allocation;

import java.util.List;
import java.util.UUID;

public record BatchSummary(
        String batchId,
        UUID employerId,
        BatchStatus status,
        int total,
        int applied,
        int rejected,
        List<LineResult> lines) {
}
