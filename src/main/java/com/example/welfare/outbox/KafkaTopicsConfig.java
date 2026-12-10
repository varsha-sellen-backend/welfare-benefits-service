package com.example.welfare.outbox;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

@Configuration(proxyBeanMethods = false)
public class KafkaTopicsConfig {

    @Bean
    NewTopic benefitAllocatedTopic() {
        return TopicBuilder.name(OutboxWriter.BENEFIT_ALLOCATED).partitions(3).build();
    }

    @Bean
    NewTopic benefitSpentTopic() {
        return TopicBuilder.name(OutboxWriter.BENEFIT_SPENT).partitions(3).build();
    }
}
