package com.PriceIQ.PriceIQ.controller;

import com.PriceIQ.PriceIQ.dto.request.PaymentRequest;
import com.PriceIQ.PriceIQ.dto.response.PaymentResponse;
import com.PriceIQ.PriceIQ.service.PaymentService;
import com.PriceIQ.PriceIQ.util.UserContextHelper;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/payments")
@RequiredArgsConstructor
public class PaymentController {

    private final PaymentService paymentService; //! NOT COMPLETED
    private final UserContextHelper userContextHelper;

    @PostMapping
    public ResponseEntity<PaymentResponse> processPayment(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKeyHeader,
            @Valid @RequestBody PaymentRequest request
    ) {
        if ((request.getIdempotencyKey() == null || request.getIdempotencyKey().isBlank())
                && idempotencyKeyHeader != null && !idempotencyKeyHeader.isBlank()) {
            request.setIdempotencyKey(idempotencyKeyHeader);
        }
        Long userId = userContextHelper.getRequiredCurrentUserId();
        return ResponseEntity.ok(paymentService.processPayment(userId, request));
    }

    @GetMapping("/{paymentId}")
    public ResponseEntity<PaymentResponse> getPaymentDetails(
            @PathVariable Long paymentId
    ) {
        Long userId = userContextHelper.getRequiredCurrentUserId();
        return ResponseEntity.ok(paymentService.getPaymentById(userId, paymentId));
    }
}