package com.example.welfare.config;

import java.time.Clock;
import java.time.ZoneId;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class TimeConfig {

    /** Benefit years follow the Italian calendar year. */
    @Bean
    Clock clock() {
        return Clock.system(ZoneId.of("Europe/Rome"));
    }
}
