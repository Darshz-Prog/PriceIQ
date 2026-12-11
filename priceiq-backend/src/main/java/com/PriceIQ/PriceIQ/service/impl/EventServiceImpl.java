package com.PriceIQ.PriceIQ.service.impl;

import com.PriceIQ.PriceIQ.dto.request.EventRequest;
import com.PriceIQ.PriceIQ.entity.Product;
import com.PriceIQ.PriceIQ.entity.User;
import com.PriceIQ.PriceIQ.entity.UserEvent;
import com.PriceIQ.PriceIQ.repository.ProductRepository;
import com.PriceIQ.PriceIQ.repository.UserEventRepository;
import com.PriceIQ.PriceIQ.repository.UserRepository;
import com.PriceIQ.PriceIQ.service.EventService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class EventServiceImpl implements EventService {

    private static final String USER_EVENTS_TOPIC = "user-events";

    private final UserEventRepository userEventRepository;
    private final OutboxService outboxService;
    private final UserRepository userRepository;
    private final ProductRepository productRepository;

    @Value("${app.outbox.enabled:true}")
    private boolean outboxEnabled = true;

    @Override
    @Async("eventTrackingExecutor")
    @Transactional
    public void trackEventAsync(EventRequest request) {
        trackEvent(request);
    }

    @Override
    @Transactional
    public void trackEvent(EventRequest request) {
        if (request == null) {
            return;
        }

        String idempotencyKey = request.getIdempotencyKey();
        if (idempotencyKey != null && !idempotencyKey.isBlank()
                && userEventRepository.existsByIdempotencyKey(idempotencyKey)) {
            log.debug("Skipping duplicate event with idempotencyKey={}", idempotencyKey);
            return;
        }

        try {
            Product productRef = request.getProductId() != null
                    ? productRepository.findById(request.getProductId()).orElse(null)
                    : null;

            User userRef = request.getUserId() != null
                    ? userRepository.findById(request.getUserId()).orElse(null)
                    : null;

            String resolvedIdempotencyKey = (idempotencyKey != null && !idempotencyKey.isBlank())
                    ? idempotencyKey
                    : null;

            UserEvent event = UserEvent.builder()
                    .user(userRef)
                    .product(productRef)
                    .eventType(request.getEventType())
                    .searchKeyword(request.getSearchKeyword())
                    .sessionId(request.getSessionId())
                    .metadata(request.getMetadata())
                    .idempotencyKey(resolvedIdempotencyKey)
                    .build();

            UserEvent saved = userEventRepository.save(event);

            String outboxEventId = resolvedIdempotencyKey != null
                    ? resolvedIdempotencyKey
                    : "evt:" + saved.getId() + ":" + UUID.randomUUID();

            if (outboxEnabled) {
                outboxService.enqueue(
                        "USER_EVENT",
                        String.valueOf(saved.getId()),
                        request.getEventType() != null ? request.getEventType().name() : "UNKNOWN",
                        USER_EVENTS_TOPIC,
                        String.valueOf(request.getUserId()),
                        outboxEventId,
                        request
                );
            }

            log.debug("Tracked event {} and enqueued outbox eventId={} for user={}",
                    request.getEventType(), outboxEventId, request.getUserId());
        } catch (DataIntegrityViolationException e) {
            log.debug("Duplicate event suppressed by unique constraint idempotencyKey={}", idempotencyKey);
        } catch (Exception e) {
            log.warn("Could not track event {}: {}", request.getEventType(), e.getMessage());
        }
    }
}