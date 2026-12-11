package com.PriceIQ.PriceIQ.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "app.cache")
@Getter
@Setter
public class CacheProperties {

    private long productTtlSeconds = 300L;

    private long trendingTtlSeconds = 120L;

    private double jitterRatio = 0.20;
}
