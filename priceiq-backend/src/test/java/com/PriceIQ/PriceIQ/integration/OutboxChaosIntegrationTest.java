package com.PriceIQ.PriceIQ.integration;

import com.PriceIQ.PriceIQ.dto.request.EventRequest;
import com.PriceIQ.PriceIQ.entity.*;
import com.PriceIQ.PriceIQ.repository.OutboxEventRepository;
import com.PriceIQ.PriceIQ.repository.ProductRepository;
import com.PriceIQ.PriceIQ.repository.UserRepository;
import com.PriceIQ.PriceIQ.service.EventService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class OutboxChaosIntegrationTest extends AbstractPostgresKafkaIntegrationTest {

    @Autowired private UserRepository userRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private OutboxEventRepository outboxEventRepository;
    @Autowired private EventService eventService;
    @Autowired private KafkaTemplate<String, String> kafkaTemplate;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JdbcTemplate jdbcTemplate;

    @Test
    void killKafkaDuring1000Operations_AfterRecoveryZeroLostEventsAndZeroDoubleCountedStats() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        User user = userRepository.save(User.builder()
                .firstName("Chaos")
                .lastName("User")
                .email("chaos_" + suffix + "@test.com")
                .password(passwordEncoder.encode("Pass123!"))
                .role(Role.USER)
                .enabled(true)
                .accountNonLocked(true)
                .build());

        Product product = productRepository.save(Product.builder()
                .name("Chaos Product " + suffix)
                .description("Desc")
                .sku("SKU-CHAOS-" + suffix)
                .brand("BrandC")
                .category("Electronics")
                .basePrice(new BigDecimal("50.00"))
                .currentPrice(new BigDecimal("50.00"))
                .stockQuantity(1000)
                .active(true)
                .build());

        // Pause Kafka container to simulate a hard Kafka outage
        kafka.getDockerClient().pauseContainerCmd(kafka.getContainerId()).exec();
        try {
            for (int i = 0; i < 1000; i++) {
                eventService.trackEvent(EventRequest.builder()
                        .userId(user.getId())
                        .productId(product.getId())
                        .eventType(EventType.PURCHASE)
                        .idempotencyKey("CHAOS-ORDER-" + suffix + "-" + i)
                        .build());
            }

            // All 1,000 events must be safely persisted in outbox_events as PENDING while Kafka is down
            assertTrue(outboxEventRepository.countByStatus(OutboxStatus.PENDING) >= 1000);
        } finally {
            // Restore Kafka
            kafka.getDockerClient().unpauseContainerCmd(kafka.getContainerId()).exec();
        }

        // Reset next_retry_at so outbox publisher drains immediately after recovery
        jdbcTemplate.update("UPDATE outbox_events SET next_retry_at = NOW() WHERE status = 'PENDING'");

        long deadline = System.nanoTime() + Duration.ofSeconds(60).toNanos();
        Long purchaseCount = 0L;
        while (System.nanoTime() < deadline) {
            long pending = outboxEventRepository.countByStatus(OutboxStatus.PENDING);
            List<Long> counts = jdbcTemplate.query(
                    "SELECT purchase_count FROM product_statistics WHERE product_id = ?",
                    (rs, rowNum) -> rs.getLong("purchase_count"),
                    product.getId());
            purchaseCount = counts.isEmpty() ? 0L : counts.get(0);
            if (pending == 0L && purchaseCount == 1000L) {
                break;
            }
            Thread.sleep(300);
        }

        assertEquals(0L, outboxEventRepository.countByStatus(OutboxStatus.PENDING), "0 events may remain pending");
        assertEquals(0L, outboxEventRepository.countByStatus(OutboxStatus.FAILED), "0 events may fail");
        assertEquals(1000L, purchaseCount, "Exactly 1,000 purchases must be counted");

        // Simulate duplicate Kafka delivery of already-processed events -> 0 double-counted statistics
        for (int i = 0; i < 10; i++) {
            String key = "CHAOS-ORDER-" + suffix + "-" + i;
            EventRequest dup = EventRequest.builder()
                    .userId(user.getId())
                    .productId(product.getId())
                    .eventType(EventType.PURCHASE)
                    .idempotencyKey(key)
                    .build();
            ProducerRecord<String, String> rec = new ProducerRecord<>(
                    "user-events",
                    String.valueOf(user.getId()),
                    objectMapper.writeValueAsString(dup)
            );
            rec.headers().add("X-Event-Id", key.getBytes(StandardCharsets.UTF_8));
            kafkaTemplate.send(rec).get();
        }

        Thread.sleep(1500);
        Long afterDupCount = jdbcTemplate.queryForObject(
                "SELECT purchase_count FROM product_statistics WHERE product_id = ?",
                Long.class,
                product.getId());
        assertEquals(1000L, afterDupCount, "Duplicate Kafka deliveries must not double-count statistics");
    }

    @Test
    void malformedMessageIsRetriedAndRoutedToDeadLetterTopic() throws Exception {
        String poisonPayload = "{malformed-json-" + UUID.randomUUID() + "}";
        kafkaTemplate.send("user-events", "poison-key", poisonPayload).get();

        Map<String, Object> consumerProps = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "dlt-verifier-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class
        );

        boolean foundInDlt = false;
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(consumerProps)) {
            consumer.subscribe(List.of("user-events-dlt"));
            long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
            while (System.nanoTime() < deadline && !foundInDlt) {
                ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(300));
                for (var rec : records) {
                    if (poisonPayload.equals(rec.value())) {
                        foundInDlt = true;
                        break;
                    }
                }
            }
        }
        assertTrue(foundInDlt, "Poison-pill message must be routed to user-events-dlt");
    }
}
