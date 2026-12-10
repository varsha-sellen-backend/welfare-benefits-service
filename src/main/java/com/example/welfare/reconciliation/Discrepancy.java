package com.example.welfare.reconciliation;

public record Discrepancy(DiscrepancyType type, String subject, String detail) {
}
