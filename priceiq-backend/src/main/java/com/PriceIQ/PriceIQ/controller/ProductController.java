package com.PriceIQ.PriceIQ.controller;

import com.PriceIQ.PriceIQ.dto.request.ProductRequest;
import com.PriceIQ.PriceIQ.dto.response.ProductFacetsResponse;
import com.PriceIQ.PriceIQ.dto.response.ProductResponse;
import com.PriceIQ.PriceIQ.service.ProductService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/products")
@RequiredArgsConstructor
public class ProductController {

        private final ProductService productService;

        @GetMapping
        public ResponseEntity<Page<ProductResponse>> getAllProducts(
                        @RequestParam(defaultValue = "0") int page,
                        @RequestParam(defaultValue = "10") int size,
                        @RequestParam(required = false) String category,
                        @RequestParam(required = false) List<String> brand,
                        @RequestParam(required = false) Double minPrice,
                        @RequestParam(required = false) Double maxPrice,
                        @RequestParam(required = false) Boolean inStock,
                        @RequestParam(required = false) String sortBy,
                        @RequestParam(required = false) String sortDirection) {
                return ResponseEntity.ok(
                                productService.getAllProducts(
                                                page, size, category, brand, minPrice, maxPrice, inStock,
                                                sortBy, sortDirection));
        }

        @GetMapping("/facets")
        public ResponseEntity<ProductFacetsResponse> getFacets() {
                return ResponseEntity.ok(productService.getFacets());
        }

        @GetMapping("/{productId}")
        public ResponseEntity<ProductResponse> getProductById(
                        @PathVariable Long productId) {
                return ResponseEntity.ok(productService.getProductById(productId));
        }

        @GetMapping("/search")
        public ResponseEntity<Page<ProductResponse>> searchProducts(
                        @RequestParam String keyword,
                        @RequestParam(defaultValue = "0") int page,
                        @RequestParam(defaultValue = "10") int size,
                        @RequestParam(required = false) String category,
                        @RequestParam(required = false) List<String> brand,
                        @RequestParam(required = false) Double minPrice,
                        @RequestParam(required = false) Double maxPrice,
                        @RequestParam(required = false) Boolean inStock,
                        @RequestParam(required = false) String sortBy,
                        @RequestParam(required = false) String sortDirection) {
                return ResponseEntity.ok(productService.searchProducts(
                                keyword, page, size, category, brand, minPrice, maxPrice, inStock,
                                sortBy, sortDirection));
        }

        @PostMapping
        @PreAuthorize("hasRole('ADMIN')")
        public ResponseEntity<ProductResponse> createProduct(
                        @Valid @RequestBody ProductRequest request) {
                return ResponseEntity.status(HttpStatus.CREATED)
                                .body(productService.createProduct(request));
        }

        @PutMapping("/{productId}")
        @PreAuthorize("hasRole('ADMIN')")
        public ResponseEntity<ProductResponse> updateProduct(
                        @PathVariable Long productId,
                        @Valid @RequestBody ProductRequest request) {
                return ResponseEntity.ok(productService.updateProduct(productId, request));
        }

        @DeleteMapping("/{productId}")
        @PreAuthorize("hasRole('ADMIN')")
        public ResponseEntity<Void> deleteProduct(
                        @PathVariable Long productId) {
                productService.deleteProduct(productId);
                return ResponseEntity.noContent().build();
        }
}
