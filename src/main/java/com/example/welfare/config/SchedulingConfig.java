package com.example.welfare.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Scheduled jobs run unless disabled; tests disable them and call the jobs directly. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "welfare.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class SchedulingConfig {
}
