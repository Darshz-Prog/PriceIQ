package com.PriceIQ.PriceIQ.integration;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.kafka.KafkaContainer;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public abstract class AbstractPostgresKafkaIntegrationTest {

    @ServiceConnection
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("priceiq_test")
            .withUsername("postgres")
            .withPassword("postgres");

    @ServiceConnection
    static final KafkaContainer kafka = new KafkaContainer("apache/kafka-native:3.8.0");

    static {
        postgres.start();
        kafka.start();
    }

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", kafka::getBootstrapServers);
        registry.add("spring.kafka.listener.auto-startup", () -> "true");
        registry.add("spring.kafka.admin.auto-create", () -> "true");
        registry.add("spring.kafka.properties.security.protocol", () -> "PLAINTEXT");
        registry.add("app.kafka.topic-partitions", () -> "2");
        registry.add("app.kafka.topic-replicas", () -> "1");
        registry.add("app.outbox.poll-interval-ms", () -> "200");
        registry.add("app.outbox.send-timeout-seconds", () -> "3");
    }
}
