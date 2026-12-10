package com.example.welfare.observability;

import java.time.Duration;
import java.time.OffsetDateTime;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** DOWN when events wait in the outbox longer than the allowed lag (Kafka unreachable or publisher stuck). */
@Component("outbox")
class OutboxHealthIndicator implements HealthIndicator {

    private final JdbcClient jdbc;
    private final Duration maxLag;

    OutboxHealthIndicator(JdbcClient jdbc, @Value("${welfare.outbox.max-lag:PT5M}") Duration maxLag) {
        this.jdbc = jdbc;
        this.maxLag = maxLag;
    }

    @Override
    public Health health() {
        long pending = jdbc.sql("select count(*) from outbox_events where published_at is null")
                .query(Long.class).single();
        OffsetDateTime oldest = jdbc.sql("select min(created_at) from outbox_events where published_at is null")
                .query(OffsetDateTime.class).optional().orElse(null);
        Duration lag = oldest == null ? Duration.ZERO : Duration.between(oldest, OffsetDateTime.now());
        Health.Builder health = lag.compareTo(maxLag) > 0 ? Health.down() : Health.up();
        return health.withDetail("pending", pending).withDetail("oldestPendingAge", lag.toString()).build();
    }
}
