package com.example.welfare.reconciliation;

import java.time.Instant;
import java.util.List;

public record ReconciliationReport(long runId, Instant startedAt, Instant finishedAt, ReconciliationStatus status,
                                   long accountsChecked, long transactionsChecked, List<Discrepancy> discrepancies) {
}
