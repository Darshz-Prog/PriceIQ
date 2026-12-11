package com.PriceIQ.PriceIQ.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BatchPricingResponse {
    private String mode;
    private int requested;
    private int processed;
    private int priceChanged;
    private long durationMs;
    private double productsPerSec;
    private long sqlWrites;
}
