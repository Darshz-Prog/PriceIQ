package com.PriceIQ.PriceIQ.controller;

import com.PriceIQ.PriceIQ.dto.request.ManualPriceUpdateRequest;
import com.PriceIQ.PriceIQ.dto.response.BatchPricingResponse;
import com.PriceIQ.PriceIQ.dto.response.PriceHistoryResponse;
import com.PriceIQ.PriceIQ.service.PricingAlgorithmService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;

@RestController
@RequestMapping("/api/v1/prices")
@RequiredArgsConstructor
public class PriceController {

    private final PricingAlgorithmService pricingAlgorithmService;

    @GetMapping("/{productId}")
    public ResponseEntity<BigDecimal> getLivePrice(
            @PathVariable Long productId,
            @RequestParam(required = false) Long userId) {
        return ResponseEntity.ok(pricingAlgorithmService.getDynamicPrice(productId, userId));
    }

    @PostMapping("/{productId}/recalculate")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<PriceHistoryResponse> recalculatePrice(
            @PathVariable Long productId,
            @RequestParam(required = false) String reason,
            @RequestParam(defaultValue = "1.0") double seasonalityFactor) {
        return ResponseEntity.ok(pricingAlgorithmService.applyDynamicPricing(productId, reason, seasonalityFactor));
    }

    @PutMapping("/{productId}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<PriceHistoryResponse> updateManualPrice(
            @PathVariable Long productId,
            @Valid @RequestBody ManualPriceUpdateRequest request) {
        return ResponseEntity.ok(pricingAlgorithmService.updateManualPrice(productId, request));
    }

    @GetMapping("/{productId}/history")
    public ResponseEntity<List<PriceHistoryResponse>> getPriceHistory(@PathVariable Long productId) {
        return ResponseEntity.ok(pricingAlgorithmService.getPriceHistory(productId));
    }

    @PostMapping("/recalculate-batch")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<BatchPricingResponse> recalculateBatch(
            @RequestParam(defaultValue = "1000") int limit,
            @RequestParam(defaultValue = "1.0") double seasonalityFactor,
            @RequestParam(defaultValue = "true") boolean optimized) {
        return ResponseEntity.ok(pricingAlgorithmService.applyDynamicPricingBatch(limit, seasonalityFactor, optimized));
    }
}
