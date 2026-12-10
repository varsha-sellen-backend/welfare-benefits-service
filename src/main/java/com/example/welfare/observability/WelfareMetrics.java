package com.example.welfare.observability;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * The service's own meters. Line counters count attempts: a line in a chunk that rolls back and is
 * retried is counted again, so use them for rates and rejection mix, and the database for exact totals.
 */
@Component
public class WelfareMetrics {

    private final MeterRegistry registry;
    private final Timer chunkTimer;

    public WelfareMetrics(MeterRegistry registry, JdbcClient jdbc) {
        this.registry = registry;
        this.chunkTimer = Timer.builder("welfare.allocation.chunk")
                .description("Time to process and commit one allocation chunk")
                .publishPercentileHistogram()
                .register(registry);
        Gauge.builder("welfare.outbox.pending", jdbc,
                        db -> db.sql("select count(*) from outbox_events where published_at is null")
                                .query(Long.class).single())
                .description("Outbox events not yet published to Kafka")
                .register(registry);
    }

    public Timer chunkTimer() {
        return chunkTimer;
    }

    public MeterRegistry registry() {
        return registry;
    }

    public void lineApplied() {
        line("applied", "none");
    }

    public void lineRejected(String reasonCode) {
        line("rejected", reasonCode);
    }

    public void batchFinished(String outcome) {
        Counter.builder("welfare.allocation.batches")
                .description("Allocation batches by final outcome of a run")
                .tag("outcome", outcome)
                .register(registry)
                .increment();
    }

    public void optimisticRetry() {
        Counter.builder("welfare.optimistic.retries")
                .description("Transactions retried after an optimistic lock conflict")
                .register(registry)
                .increment();
    }

    private void line(String outcome, String reason) {
        Counter.builder("welfare.allocation.lines")
                .description("Allocation lines by outcome and rejection reason")
                .tag("outcome", outcome)
                .tag("reason", reason)
                .register(registry)
                .increment();
    }
}
