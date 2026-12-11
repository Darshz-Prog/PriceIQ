package com.PriceIQ.PriceIQ.service.impl;

import com.PriceIQ.PriceIQ.entity.OutboxEvent;
import com.PriceIQ.PriceIQ.entity.OutboxStatus;
import com.PriceIQ.PriceIQ.repository.OutboxEventRepository;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.outbox.enabled", havingValue = "true", matchIfMissing = true)
public class OutboxPublisher {

    private static final int BATCH_SIZE = 200;
    private static final int MAX_RETRIES = 50;

    private final OutboxEventRepository outboxEventRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;

    @Autowired(required = false)
    private MeterRegistry meterRegistry;

    @Value("${app.outbox.send-timeout-seconds:5}")
    private long sendTimeoutSeconds;

    @Scheduled(fixedDelayString = "${app.outbox.poll-interval-ms:500}")
    public void scheduledPublish() {
        int processed;
        do {
            processed = publishNextBatch();
        } while (processed == BATCH_SIZE);
    }

    @Transactional
    public int publishNextBatch() {
        List<OutboxEvent> batch = outboxEventRepository.findPendingBatchForUpdate(LocalDateTime.now(), BATCH_SIZE);
        if (batch.isEmpty()) {
            return 0;
        }

        // Pipeline all Kafka sends in parallel so the DB transaction is not held across 200 sequential round-trips
        List<CompletableFuture<SendResult<String, String>>> futures = new ArrayList<>(batch.size());
        for (OutboxEvent event : batch) {
            ProducerRecord<String, String> record = new ProducerRecord<>(
                    event.getTopic(),
                    event.getPartitionKey(),
                    event.getPayload()
            );
            record.headers().add("X-Event-Id", event.getEventId().getBytes(StandardCharsets.UTF_8));
            try {
                futures.add(kafkaTemplate.send(record));
            } catch (Exception ex) {
                futures.add(CompletableFuture.failedFuture(ex));
            }
        }

        for (int i = 0; i < batch.size(); i++) {
            OutboxEvent event = batch.get(i);
            try {
                futures.get(i).get(sendTimeoutSeconds, TimeUnit.SECONDS);
                event.setStatus(OutboxStatus.PUBLISHED);
                event.setPublishedAt(LocalDateTime.now());
                event.setLastError(null);
            } catch (Exception ex) {
                if (meterRegistry != null) {
                    meterRegistry.counter("priceiq.outbox.publish.failures", "topic", event.getTopic()).increment();
                }
                int retries = event.getRetryCount() + 1;
                event.setRetryCount(retries);
                event.setLastError(truncate(ex.getMessage(), 1000));
                if (retries >= MAX_RETRIES) {
                    event.setStatus(OutboxStatus.FAILED);
                    log.error("Outbox eventId={} permanently failed after {} retries", event.getEventId(), retries, ex);
                } else {
                    long backoffSeconds = Math.min(30L, 1L << Math.min(retries, 5));
                    event.setNextRetryAt(LocalDateTime.now().plusSeconds(backoffSeconds));
                    log.warn("Outbox publish failed for eventId={}, retry={} scheduled in {}s: {}",
                            event.getEventId(), retries, backoffSeconds, ex.getMessage());
                }
            }
        }

        outboxEventRepository.saveAll(batch);
        return batch.size();
    }

    private String truncate(String s, int maxLen) {
        if (s == null) return null;
        return s.length() <= maxLen ? s : s.substring(0, maxLen);
    }
}
