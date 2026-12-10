package com.example.welfare.outbox;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.example.welfare.IntegrationTest;
import com.example.welfare.TestData;
import com.example.welfare.allocation.AllocationBatchRequest;
import com.example.welfare.allocation.AllocationBatchService;
import com.example.welfare.allocation.AllocationLine;
import com.example.welfare.allocation.BenefitCategory;
import com.example.welfare.spending.Spend;
import com.example.welfare.spending.SpendService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.kafka.KafkaConnectionDetails;
import org.springframework.jdbc.core.simple.JdbcClient;

@IntegrationTest
class OutboxTest {

    @Autowired
    AllocationBatchService batches;

    @Autowired
    SpendService spends;

    @Autowired
    OutboxPublisher publisher;

    @Autowired
    TestData testData;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    KafkaConnectionDetails kafka;

    @Autowired
    ObjectMapper json;

    @Test
    void appliedLinesWriteOneAllocatedEventEachAndRejectedLinesWriteNone() {
        UUID employer = testData.fundedEmployer(100_00);
        String batchId = "batch-" + UUID.randomUUID();
        batches.submit(new AllocationBatchRequest(batchId, employer, List.of(
                new AllocationLine(testData.employeeOf(employer), BenefitCategory.MEAL, 60_00),
                new AllocationLine(testData.employeeOf(employer), BenefitCategory.MEAL, 60_00),   // insufficient funds
                new AllocationLine(testData.employeeOf(employer), BenefitCategory.MEAL, 40_00))));

        List<JsonNode> events = outboxPayloads("benefit.allocated", batchId);
        assertThat(events).hasSize(2);
        assertThat(events).extracting(e -> e.get("lineNo").asInt()).containsExactlyInAnyOrder(1, 3);
        assertThat(events.get(0).get("amountMinor").asLong()).isPositive();
        assertThat(events.get(0).get("currency").asText()).isEqualTo("EUR");
    }

    @Test
    void publisherSendsAllocatedAndSpentEventsToKafkaAndMarksThemPublished() throws Exception {
        UUID employee = testData.employeeWithWallet(100_00);
        Spend spend = spends.capture(spends.authorize(employee, UUID.randomUUID(), 25_00, "k-" + UUID.randomUUID()).id(), 25_00);

        try (KafkaConsumer<String, String> consumer = consumer()) {
            consumer.subscribe(List.of("benefit.allocated", "benefit.spent"));
            publisher.publishPending();

            List<ConsumerRecord<String, String>> received = new ArrayList<>();
            long deadline = System.currentTimeMillis() + 20_000;
            while (System.currentTimeMillis() < deadline && !containsSpend(received, spend.id())) {
                consumer.poll(Duration.ofMillis(500)).forEach(received::add);
            }

            ConsumerRecord<String, String> spent = received.stream()
                    .filter(r -> r.topic().equals("benefit.spent") && r.value().contains(spend.id().toString()))
                    .findFirst().orElseThrow();
            assertThat(spent.key()).isEqualTo(employee.toString());
            JsonNode payload = json.readTree(spent.value());
            assertThat(payload.get("amountMinor").asLong()).isEqualTo(25_00);
            assertThat(spent.headers().lastHeader("eventId")).isNotNull();
            assertThat(received).anyMatch(r -> r.topic().equals("benefit.allocated")
                    && r.key().equals(employee.toString()));
        }
        assertThat(jdbc.sql("select count(*) from outbox_events where published_at is null")
                .query(Long.class).single()).isZero();
    }

    @Test
    void publishingTwiceDoesNotResendPublishedEvents() {
        testData.employeeWithWallet(10_00);
        int first = publisher.publishPending();
        int second = publisher.publishPending();

        assertThat(first).isPositive();
        assertThat(second).isZero();
    }

    private boolean containsSpend(List<ConsumerRecord<String, String>> records, UUID spendId) {
        return records.stream().anyMatch(r -> r.topic().equals("benefit.spent") && r.value().contains(spendId.toString()));
    }

    private List<JsonNode> outboxPayloads(String type, String batchId) {
        return jdbc.sql("select payload::text from outbox_events where event_type = :type and payload->>'batchId' = :batch")
                .param("type", type).param("batch", batchId)
                .query(String.class).list().stream()
                .map(text -> {
                    try {
                        return json.readTree(text);
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                }).toList();
    }

    private KafkaConsumer<String, String> consumer() {
        return new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, String.join(",", kafka.getBootstrapServers()),
                ConsumerConfig.GROUP_ID_CONFIG, "test-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class));
    }
}
