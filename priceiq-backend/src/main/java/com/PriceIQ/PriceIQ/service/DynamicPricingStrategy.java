package com.PriceIQ.PriceIQ.service;

import com.PriceIQ.PriceIQ.entity.PricingWeight;
import com.PriceIQ.PriceIQ.entity.Product;
import com.PriceIQ.PriceIQ.entity.ProductStatistic;

import java.math.BigDecimal;

/**
 * Modular strategy interface for computing dynamic product prices.
 * Implementations can range from rule/demand-based heuristics to ML model clients.
 */
public interface DynamicPricingStrategy {

    String getStrategyName();

    BigDecimal computeTargetPrice(Product product, PricingContext context);

    record PricingContext(
            ProductStatistic stats,
            PricingWeight weights,
            double seasonalityFactor
    ) {}
}
