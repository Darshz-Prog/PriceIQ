package com.PriceIQ.PriceIQ.dto.request;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@Data
public class ProductRequest {

    @NotBlank
    private String name;

    private String description;

    @NotBlank
    private String sku;

    @NotBlank
    private String brand;

    @NotBlank
    private String category;

    @NotNull
    @DecimalMin("0.01")
    private BigDecimal basePrice;

    @NotNull
    @DecimalMin("0.01")
    private BigDecimal currentPrice;

    @NotNull
    @Min(0)
    private Integer stockQuantity;

    private Boolean active;

    private List<ProductImageRequest> images;

    private Map<String, String> attributes;
}
