package com.example.welfare.outbox;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Transactional outbox: events are rows written in the same database transaction as the change they
 * describe, so an event exists if and only if the change committed. {@link OutboxPublisher} sends them.
 */
@Component
public class OutboxWriter {

    public static final String BENEFIT_ALLOCATED = "benefit.allocated";
    public static final String BENEFIT_SPENT = "benefit.spent";

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    public OutboxWriter(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /** Must run inside the caller's transaction. */
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID append(String eventType, String key, Map<String, Object> data) {
        UUID eventId = UUID.randomUUID();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventId", eventId);
        payload.put("type", eventType);
        payload.put("occurredAt", Instant.now().toString());
        payload.putAll(data);
        jdbc.sql("""
                        insert into outbox_events (event_id, event_type, topic, message_key, payload)
                        values (:id, :type, :topic, :key, cast(:payload as jsonb))""")
                .param("id", eventId)
                .param("type", eventType)
                .param("topic", eventType)
                .param("key", key)
                .param("payload", toJson(payload))
                .update();
        return eventId;
    }

    private String toJson(Map<String, Object> payload) {
        try {
            return json.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Event payload is not serialisable", e);
        }
    }
}
