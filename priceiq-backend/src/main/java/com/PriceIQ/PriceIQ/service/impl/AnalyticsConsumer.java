package com.PriceIQ.PriceIQ.service.impl;

import com.PriceIQ.PriceIQ.dto.request.EventRequest;
import com.PriceIQ.PriceIQ.service.RedisCacheService;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Consumer group: analytics-service
 *
 * Idempotently maintains pre-aggregated product_statistics using processed_events
 * and atomic SQL UPSERTs. Failures propagate to Kafka error handler for retry/DLQ.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AnalyticsConsumer {

    private static final String GROUP_ID = "analytics-service";

    private static final String UPSERT_STAT_SQL = """
            INSERT INTO product_statistics (product_id, view_count, cart_count, purchase_count)
            VALUES (?, ?, ?, ?)
            ON CONFLICT (product_id) DO UPDATE SET
                view_count = product_statistics.view_count + EXCLUDED.view_count,
                cart_count = product_statistics.cart_count + EXCLUDED.cart_count,
                purchase_count = product_statistics.purchase_count + EXCLUDED.purchase_count
            """;

    private final EventDeduplicationService deduplicationService;
    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    @Autowired(required = false)
    private RedisCacheService redisCacheService;

    @KafkaListener(topics = "user-events", groupId = GROUP_ID)
    @Transactional
    public void consume(
            String message,
            @Header(value = "X-Event-Id", required = false) String headerEventId) {
        EventRequest event;
        try {
            event = objectMapper.readValue(message, EventRequest.class);
        } catch (Exception e) {
            throw new IllegalArgumentException("[analytics-service] Malformed event payload: " + message, e);
        }

        String eventId = deduplicationService.resolveEventId(headerEventId, event.getIdempotencyKey(), message);
        if (!deduplicationService.markIfFirstTime(GROUP_ID, eventId)) {
            log.debug("[analytics-service] Skipping duplicate eventId={}", eventId);
            return;
        }

        if (event.getProductId() == null || event.getEventType() == null) {
            return;
        }

        long viewDelta = 0;
        long cartDelta = 0;
        long purchaseDelta = 0;

        switch (event.getEventType()) {
            case PRODUCT_VIEW, PRODUCT_CLICK -> viewDelta = 1;
            case ADD_TO_CART -> cartDelta = 1;
            case PURCHASE -> purchaseDelta = 1;
            default -> {
                return;
            }
        }

        jdbcTemplate.update(UPSERT_STAT_SQL, event.getProductId(), viewDelta, cartDelta, purchaseDelta);

        if (redisCacheService != null && (cartDelta > 0 || purchaseDelta > 0)) {
            redisCacheService.deleteByPrefix("recommendations:trending:");
        }

        log.debug("[analytics-service] Updated stats for product={} event={} (eventId={})",
                event.getProductId(), event.getEventType(), eventId);
    }
}
