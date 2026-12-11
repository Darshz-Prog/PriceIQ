package com.PriceIQ.PriceIQ.service;

import com.PriceIQ.PriceIQ.dto.request.ManualPriceUpdateRequest;
import com.PriceIQ.PriceIQ.dto.request.PricingWeightsRequest;
import com.PriceIQ.PriceIQ.dto.response.BatchPricingResponse;
import com.PriceIQ.PriceIQ.dto.response.PriceHistoryResponse;

import java.math.BigDecimal;
import java.util.List;

public interface PricingAlgorithmService {

    BigDecimal getDynamicPrice(Long productId, Long userId);

    PriceHistoryResponse applyDynamicPricing(Long productId, String reason, double seasonalityFactor);

    PriceHistoryResponse updateManualPrice(Long productId, ManualPriceUpdateRequest request);

    List<PriceHistoryResponse> getPriceHistory(Long productId);

    void updatePricingWeights(PricingWeightsRequest request);

    BatchPricingResponse applyDynamicPricingBatch(int limit, double seasonalityFactor, boolean optimized);
}
