package com.PriceIQ.PriceIQ.service;

import com.PriceIQ.PriceIQ.dto.request.ProductRequest;
import com.PriceIQ.PriceIQ.dto.response.ProductFacetsResponse;
import com.PriceIQ.PriceIQ.dto.response.ProductResponse;
import org.springframework.data.domain.Page;

import java.util.List;

public interface ProductService {

    Page<ProductResponse> getAllProducts(
            int page,
            int size,
            String category,
            List<String> brand,
            Double minPrice,
            Double maxPrice,
            Boolean inStock,
            String sortBy,
            String sortDirection
    );

    ProductFacetsResponse getFacets();

    ProductResponse getProductById(Long productId);

    Page<ProductResponse> searchProducts(
            String keyword,
            int page,
            int size,
            String category,
            List<String> brand,
            Double minPrice,
            Double maxPrice,
            Boolean inStock,
            String sortBy,
            String sortDirection
    );

    ProductResponse createProduct(ProductRequest request);

    ProductResponse updateProduct(Long productId, ProductRequest request);

    void deleteProduct(Long productId);
}
