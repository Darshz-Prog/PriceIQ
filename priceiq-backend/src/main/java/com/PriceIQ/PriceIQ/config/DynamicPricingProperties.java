package com.PriceIQ.PriceIQ.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

@Component
@ConfigurationProperties(prefix = "app.pricing")
@Getter
@Setter
public class DynamicPricingProperties {

    /**
     * Default price floor as a multiplier of basePrice when product.minPrice is not set.
     */
    private BigDecimal minFloorMultiplier = new BigDecimal("0.50");

    /**
     * Default price ceiling as a multiplier of basePrice when product.maxPrice is not set.
     */
    private BigDecimal maxCeilingMultiplier = new BigDecimal("2.00");

    /**
     * Maximum allowed daily price change fraction (e.g. 0.15 = +/-15% in 24h).
     */
    private BigDecimal maxDailyChangePercent = new BigDecimal("0.15");

    /**
     * Absolute minimum allowed price in the system.
     */
    private BigDecimal absoluteMinPrice = new BigDecimal("0.01");
}
