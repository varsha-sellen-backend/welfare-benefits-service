package com.example.welfare;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/** Marks a full Spring Boot integration test backed by Testcontainers. */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "welfare.scheduling.enabled=false") // tests call scheduled jobs directly
@Import({TestcontainersConfiguration.class, TestData.class})
public @interface IntegrationTest {
}
