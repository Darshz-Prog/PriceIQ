package com.PriceIQ.PriceIQ.dto.request;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.math.BigDecimal;

@Data
public class ManualPriceUpdateRequest {

    @NotNull
    @DecimalMin("0.01")
    private BigDecimal newPrice;

    @NotBlank
    private String reason;

    private String changedBy;
}
