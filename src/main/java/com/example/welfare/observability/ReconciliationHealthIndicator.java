package com.example.welfare.observability;

import com.example.welfare.reconciliation.ReconciliationJob;
import com.example.welfare.reconciliation.ReconciliationStatus;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

/** Reports the latest reconciliation run; DOWN if it found discrepancies. Not part of the liveness probe. */
@Component("reconciliation")
class ReconciliationHealthIndicator implements HealthIndicator {

    private final ReconciliationJob reconciliation;

    ReconciliationHealthIndicator(ReconciliationJob reconciliation) {
        this.reconciliation = reconciliation;
    }

    @Override
    public Health health() {
        return reconciliation.latest()
                .map(run -> (run.status() == ReconciliationStatus.OK ? Health.up() : Health.down())
                        .withDetail("runId", run.runId())
                        .withDetail("finishedAt", run.finishedAt().toString())
                        .withDetail("discrepancies", run.discrepancies().size())
                        .build())
                .orElseGet(() -> Health.up().withDetail("runId", "none yet").build());
    }
}
