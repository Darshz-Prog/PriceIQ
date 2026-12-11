package com.PriceIQ.PriceIQ.service;

import com.PriceIQ.PriceIQ.entity.PricingWeight;
import com.PriceIQ.PriceIQ.entity.Product;
import com.PriceIQ.PriceIQ.entity.ProductStatistic;
import com.PriceIQ.PriceIQ.service.impl.DemandBasedPricingStrategy;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class DynamicPricingStrategyTest {

    private final DemandBasedPricingStrategy strategy = new DemandBasedPricingStrategy();

    @Test
    void highDemandAndLowStockIncreasesPrice() {
        Product product = Product.builder()
                .id(1L)
                .basePrice(new BigDecimal("100.00"))
                .currentPrice(new BigDecimal("100.00"))
                .stockQuantity(3)
                .build();
        ProductStatistic stats = ProductStatistic.builder()
                .productId(1L)
                .viewCount(1000L)
                .cartCount(150L)
                .purchaseCount(60L)
                .build();
        PricingWeight weights = PricingWeight.builder()
                .demandWeight(0.5)
                .stockWeight(0.3)
                .seasonalWeight(0.2)
                .competitorWeight(0.0)
                .loyaltyWeight(0.0)
                .build();

        BigDecimal target = strategy.computeTargetPrice(
                product, new DynamicPricingStrategy.PricingContext(stats, weights, 1.2));

        assertTrue(target.compareTo(new BigDecimal("100.00")) > 0);
    }

    @Test
    void lowDemandAndOffSeasonDecreasesPrice() {
        Product product = Product.builder()
                .id(2L)
                .basePrice(new BigDecimal("100.00"))
                .currentPrice(new BigDecimal("100.00"))
                .stockQuantity(150)
                .build();
        ProductStatistic stats = ProductStatistic.builder()
                .productId(2L)
                .viewCount(2L)
                .cartCount(0L)
                .purchaseCount(0L)
                .build();
        PricingWeight weights = PricingWeight.builder()
                .demandWeight(0.5)
                .stockWeight(0.3)
                .seasonalWeight(0.2)
                .competitorWeight(0.0)
                .loyaltyWeight(0.0)
                .build();

        BigDecimal target = strategy.computeTargetPrice(
                product, new DynamicPricingStrategy.PricingContext(stats, weights, 0.7));

        assertTrue(target.compareTo(new BigDecimal("100.00")) < 0);
    }
}
