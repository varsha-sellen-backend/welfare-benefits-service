package com.example.welfare.outbox;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sends unpublished outbox rows to Kafka in id order and marks them published. Delivery is at least once:
 * if the process dies after Kafka acknowledged but before the row is marked, the event is sent again, so
 * consumers deduplicate on the {@code eventId} header. Rows are claimed with SKIP LOCKED, so several
 * instances can run the publisher without sending the same row at the same time.
 */
@Component
public class OutboxPublisher {

    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);
    private static final int PAGE = 200;

    record OutboxRow(long id, UUID eventId, String topic, String key, String payload) {
    }

    private final JdbcClient jdbc;
    private final KafkaTemplate<String, String> kafka;
    private final TransactionTemplate transactions;

    public OutboxPublisher(JdbcClient jdbc, KafkaTemplate<String, String> kafka, TransactionTemplate transactions) {
        this.jdbc = jdbc;
        this.kafka = kafka;
        this.transactions = transactions;
    }

    @Scheduled(fixedDelayString = "${welfare.outbox.interval:PT2S}")
    public int publishPending() {
        int total = 0;
        int sent;
        do {
            sent = publishPage();
            total += sent;
        } while (sent == PAGE);
        if (total > 0) {
            log.info("Published {} outbox events", total);
        }
        return total;
    }

    private int publishPage() {
        Integer sent = transactions.execute(status -> {
            List<OutboxRow> rows = jdbc.sql("""
                            select id, event_id, topic, message_key, payload::text as payload from outbox_events
                            where published_at is null order by id limit :limit for update skip locked""")
                    .param("limit", PAGE)
                    .query((rs, n) -> new OutboxRow(rs.getLong("id"), rs.getObject("event_id", UUID.class),
                            rs.getString("topic"), rs.getString("message_key"), rs.getString("payload")))
                    .list();
            for (OutboxRow row : rows) {
                send(row);
                jdbc.sql("update outbox_events set published_at = now() where id = :id").param("id", row.id()).update();
            }
            return rows.size();
        });
        return sent == null ? 0 : sent;
    }

    private void send(OutboxRow row) {
        ProducerRecord<String, String> record = new ProducerRecord<>(row.topic(), row.key(), row.payload());
        record.headers().add("eventId", row.eventId().toString().getBytes(StandardCharsets.UTF_8));
        try {
            kafka.send(record).get(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while publishing " + row.eventId(), e);
        } catch (ExecutionException | TimeoutException e) {
            // the transaction rolls back, the row stays unpublished and is retried on the next run
            throw new IllegalStateException("Kafka did not acknowledge event " + row.eventId(), e);
        }
    }
}
