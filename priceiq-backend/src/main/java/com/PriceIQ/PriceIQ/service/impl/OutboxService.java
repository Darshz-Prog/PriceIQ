package com.PriceIQ.PriceIQ.service.impl;

import com.PriceIQ.PriceIQ.entity.OutboxEvent;
import com.PriceIQ.PriceIQ.entity.OutboxStatus;
import com.PriceIQ.PriceIQ.repository.OutboxEventRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class OutboxService {

    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;

    @Transactional(propagation = Propagation.REQUIRED)
    public OutboxEvent enqueue(
            String aggregateType,
            String aggregateId,
            String eventType,
            String topic,
            String partitionKey,
            String eventId,
            Object payloadObject) {

        String resolvedEventId = (eventId != null && !eventId.isBlank())
                ? eventId
                : UUID.randomUUID().toString();

        if (outboxEventRepository.existsByEventId(resolvedEventId)) {
            log.debug("Skipping duplicate outbox eventId={}", resolvedEventId);
            return null;
        }

        String payload;
        try {
            payload = (payloadObject instanceof String s)
                    ? s
                    : objectMapper.writeValueAsString(payloadObject);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize outbox payload for eventId=" + resolvedEventId, e);
        }

        OutboxEvent outboxEvent = OutboxEvent.builder()
                .eventId(resolvedEventId)
                .aggregateType(aggregateType)
                .aggregateId(aggregateId)
                .eventType(eventType)
                .topic(topic)
                .partitionKey(partitionKey)
                .payload(payload)
                .status(OutboxStatus.PENDING)
                .retryCount(0)
                .nextRetryAt(LocalDateTime.now())
                .createdAt(LocalDateTime.now())
                .build();

        return outboxEventRepository.save(outboxEvent);
    }
}
