package com.PriceIQ.PriceIQ.service.impl;

import com.PriceIQ.PriceIQ.dto.event.PriceChangedEvent;
import com.PriceIQ.PriceIQ.repository.CartItemRepository;
import com.PriceIQ.PriceIQ.repository.WishlistRepository;
import com.PriceIQ.PriceIQ.service.NotificationService;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Consumer group: notification-service
 *
 * Listens to PRICE_CHANGED events, deduplicates events and recipients (wishlist + active cart),
 * and sends idempotent price-drop notifications.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PriceChangeConsumer {

    private static final String GROUP_ID = "notification-service";

    private final EventDeduplicationService deduplicationService;
    private final WishlistRepository wishlistRepository;
    private final CartItemRepository cartItemRepository;
    private final NotificationService notificationService;
    private final ObjectMapper objectMapper;

    @KafkaListener(topics = "price-events", groupId = GROUP_ID)
    @Transactional
    public void consume(
            String message,
            @Header(value = "X-Event-Id", required = false) String headerEventId) {
        PriceChangedEvent event;
        try {
            event = objectMapper.readValue(message, PriceChangedEvent.class);
        } catch (Exception e) {
            throw new IllegalArgumentException("[notification-service] Malformed price event payload: " + message, e);
        }

        String eventId = deduplicationService.resolveEventId(headerEventId, event.getEventId(), message);
        if (!deduplicationService.markIfFirstTime(GROUP_ID, eventId)) {
            log.debug("[notification-service] Skipping duplicate price eventId={}", eventId);
            return;
        }

        if (event.getNewPrice() == null || event.getOldPrice() == null
                || event.getNewPrice().compareTo(event.getOldPrice()) >= 0) {
            return; // Only notify on price drops
        }

        Set<Long> recipientUserIds = new LinkedHashSet<>();
        recipientUserIds.addAll(wishlistRepository.findDistinctUserIdsByProductId(event.getProductId()));
        recipientUserIds.addAll(cartItemRepository.findDistinctUserIdsWithActiveCartByProductId(event.getProductId()));

        for (Long userId : recipientUserIds) {
            notificationService.sendPriceDropAlertIdempotent(
                    userId,
                    event.getProductId(),
                    eventId,
                    event.getOldPrice(),
                    event.getNewPrice()
            );
        }

        log.debug("[notification-service] Notified {} unique users of price drop for product={}",
                recipientUserIds.size(), event.getProductId());
    }
}
