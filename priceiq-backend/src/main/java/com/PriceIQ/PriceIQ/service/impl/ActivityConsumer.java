package com.PriceIQ.PriceIQ.service.impl;

import com.PriceIQ.PriceIQ.dto.request.EventRequest;
import com.PriceIQ.PriceIQ.entity.Product;
import com.PriceIQ.PriceIQ.entity.User;
import com.PriceIQ.PriceIQ.entity.UserEvent;
import com.PriceIQ.PriceIQ.repository.UserEventRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Consumer group: activity-db-service
 *
 * Idempotently persists consumed events to user_events (deduplicated via processed_events
 * and user_events.idempotency_key). Failures propagate to Kafka error handler for retry/DLQ.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ActivityConsumer {

    private static final String GROUP_ID = "activity-db-service";

    private final UserEventRepository userEventRepository;
    private final EventDeduplicationService deduplicationService;
    private final ObjectMapper objectMapper;

    @KafkaListener(topics = "user-events", groupId = GROUP_ID)
    @Transactional
    public void consume(
            String message,
            @Header(value = "X-Event-Id", required = false) String headerEventId) {
        EventRequest event;
        try {
            event = objectMapper.readValue(message, EventRequest.class);
        } catch (Exception e) {
            throw new IllegalArgumentException("[activity-db-service] Malformed event payload: " + message, e);
        }

        String eventId = deduplicationService.resolveEventId(headerEventId, event.getIdempotencyKey(), message);
        if (!deduplicationService.markIfFirstTime(GROUP_ID, eventId)) {
            log.debug("[activity-db-service] Skipping duplicate eventId={}", eventId);
            return;
        }

        if (event.getIdempotencyKey() != null && !event.getIdempotencyKey().isBlank()
                && userEventRepository.existsByIdempotencyKey(event.getIdempotencyKey())) {
            log.debug("[activity-db-service] Event already stored with idempotencyKey={}", event.getIdempotencyKey());
            return;
        }

        User userRef = event.getUserId() != null
                ? User.builder().id(event.getUserId()).build()
                : null;

        Product productRef = event.getProductId() != null
                ? Product.builder().id(event.getProductId()).build()
                : null;

        String keyToStore = (event.getIdempotencyKey() != null && !event.getIdempotencyKey().isBlank())
                ? event.getIdempotencyKey()
                : "kafka:" + eventId;

        if (userEventRepository.existsByIdempotencyKey(keyToStore)) {
            return;
        }

        UserEvent userEvent = UserEvent.builder()
                .user(userRef)
                .product(productRef)
                .eventType(event.getEventType())
                .searchKeyword(event.getSearchKeyword())
                .sessionId(event.getSessionId())
                .metadata(event.getMetadata())
                .idempotencyKey(keyToStore)
                .build();

        userEventRepository.save(userEvent);

        log.debug("[activity-db-service] Stored event {} for user={} (eventId={})",
                event.getEventType(), event.getUserId(), eventId);
    }
}
