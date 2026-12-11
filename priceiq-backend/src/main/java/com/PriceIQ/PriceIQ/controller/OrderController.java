package com.PriceIQ.PriceIQ.controller;

import com.PriceIQ.PriceIQ.dto.request.OrderRequest;
import com.PriceIQ.PriceIQ.dto.response.OrderResponse;
import com.PriceIQ.PriceIQ.service.OrderService;
import com.PriceIQ.PriceIQ.util.UserContextHelper;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/orders")
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orderService;
    private final UserContextHelper userContextHelper;

    @PostMapping
    public ResponseEntity<OrderResponse> createOrder(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKeyHeader,
            @Valid @RequestBody OrderRequest request
    ) {
        if ((request.getIdempotencyKey() == null || request.getIdempotencyKey().isBlank())
                && idempotencyKeyHeader != null && !idempotencyKeyHeader.isBlank()) {
            request.setIdempotencyKey(idempotencyKeyHeader);
        }
        Long userId = userContextHelper.getRequiredCurrentUserId();
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(orderService.createOrder(userId, request));
    }

    @GetMapping("/{orderId}")
    public ResponseEntity<OrderResponse> getOrderById(
            @PathVariable Long orderId
    ) {
        Long userId = userContextHelper.getRequiredCurrentUserId();
        return ResponseEntity.ok(orderService.getOrderById(userId, orderId));
    }

    @GetMapping
    public ResponseEntity<?> getOrderHistory() {
        Long userId = userContextHelper.getRequiredCurrentUserId();
        return ResponseEntity.ok(orderService.getOrderHistory(userId));
    }
}