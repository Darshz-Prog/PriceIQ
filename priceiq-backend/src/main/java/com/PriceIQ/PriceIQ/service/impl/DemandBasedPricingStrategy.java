package com.PriceIQ.PriceIQ.service.impl;

import com.PriceIQ.PriceIQ.entity.PricingWeight;
import com.PriceIQ.PriceIQ.entity.Product;
import com.PriceIQ.PriceIQ.entity.ProductStatistic;
import com.PriceIQ.PriceIQ.service.DynamicPricingStrategy;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;

@Component
public class DemandBasedPricingStrategy implements DynamicPricingStrategy {

    @Override
    public String getStrategyName() {
        return "DEMAND_BASED_V1";
    }

    @Override
    public BigDecimal computeTargetPrice(Product product, PricingContext context) {
        BigDecimal base = product.getBasePrice();
        ProductStatistic stats = context.stats();
        PricingWeight weights = context.weights();

        double demandWeight = weights != null ? weights.getDemandWeight() : 0.4;
        double stockWeight = weights != null ? weights.getStockWeight() : 0.3;
        double seasonalWeight = weights != null ? weights.getSeasonalWeight() : 0.3;

        long views = stats != null ? stats.getViewCount() : 0L;
        long carts = stats != null ? stats.getCartCount() : 0L;
        long purchases = stats != null ? stats.getPurchaseCount() : 0L;

        // Demand signal in [-1.0, +1.0]
        double engagementScore = views * 0.05 + carts * 0.25 + purchases * 1.0;
        double demandSignal;
        if (engagementScore >= 50.0) {
            demandSignal = Math.min(1.0, (engagementScore - 50.0) / 100.0 + 0.25);
        } else if (engagementScore <= 5.0) {
            demandSignal = -0.5; // Low/declining demand
        } else {
            demandSignal = (engagementScore - 20.0) / 60.0;
        }

        // Stock scarcity signal in [-0.5, +1.0]
        int stock = product.getStockQuantity() != null ? product.getStockQuantity() : 0;
        double stockSignal;
        if (stock <= 5) {
            stockSignal = 0.8;
        } else if (stock <= 15) {
            stockSignal = 0.3;
        } else if (stock >= 100) {
            stockSignal = -0.4; // Overstock encourages markdown
        } else {
            stockSignal = 0.0;
        }

        // Seasonality signal centered around 1.0 (e.g., 1.2 peak -> +0.2, 0.8 off-season -> -0.2)
        double seasonalSignal = Math.max(-1.0, Math.min(1.0, (context.seasonalityFactor() - 1.0) * 2.0));

        double totalWeight = Math.max(0.01, demandWeight + stockWeight + seasonalWeight);
        double composite = (demandSignal * demandWeight + stockSignal * stockWeight + seasonalSignal * seasonalWeight)
                / totalWeight;

        // Map composite [-1, +1] to +/- 20% raw target adjustment around basePrice
        double multiplier = 1.0 + Math.max(-0.20, Math.min(0.20, composite * 0.20));
        return base.multiply(BigDecimal.valueOf(multiplier)).setScale(2, RoundingMode.HALF_UP);
    }
}
