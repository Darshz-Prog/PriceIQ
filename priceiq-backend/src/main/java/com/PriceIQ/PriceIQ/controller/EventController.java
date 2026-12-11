package com.PriceIQ.PriceIQ.controller;

import com.PriceIQ.PriceIQ.dto.request.ClientEventRequest;
import com.PriceIQ.PriceIQ.dto.request.EventRequest;
import com.PriceIQ.PriceIQ.dto.response.GenericSuccessResponse;
import com.PriceIQ.PriceIQ.entity.EventType;
import com.PriceIQ.PriceIQ.exception.InvalidRequestException;
import com.PriceIQ.PriceIQ.service.EventService;
import com.PriceIQ.PriceIQ.util.UserContextHelper;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/events")
@RequiredArgsConstructor
public class EventController {

    private final EventService eventService;
    private final UserContextHelper userContextHelper;

    /**
     * Client-triggered event tracking. Only PRODUCT_VIEW is permitted from clients;
     * ADD_TO_CART and PURCHASE are generated server-side.
     */
    @PostMapping
    public ResponseEntity<GenericSuccessResponse> trackEvent(
            @Valid @RequestBody ClientEventRequest request
    ) {
        if (request.getEventType() != EventType.PRODUCT_VIEW) {
            throw new InvalidRequestException("Only PRODUCT_VIEW events may be submitted by clients");
        }

        Long userId = userContextHelper.getRequiredCurrentUserId();
        EventRequest internalRequest = EventRequest.builder()
                .userId(userId)
                .eventType(EventType.PRODUCT_VIEW)
                .productId(request.getProductId())
                .searchKeyword(request.getSearchKeyword())
                .sessionId(request.getSessionId())
                .metadata(request.getMetadata())
                .idempotencyKey(request.getIdempotencyKey())
                .build();

        eventService.trackEvent(internalRequest);
        return ResponseEntity.ok(new GenericSuccessResponse(true, "Event tracked successfully"));
    }
}