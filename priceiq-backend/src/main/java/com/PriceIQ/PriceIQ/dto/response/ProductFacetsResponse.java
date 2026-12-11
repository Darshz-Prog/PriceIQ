package com.PriceIQ.PriceIQ.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProductFacetsResponse {

    private List<FacetValue> categories;
    private List<FacetValue> brands;
    private BigDecimal minPrice;
    private BigDecimal maxPrice;
    private Long totalProducts;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class FacetValue {
        private String value;
        private Long count;
    }
}
