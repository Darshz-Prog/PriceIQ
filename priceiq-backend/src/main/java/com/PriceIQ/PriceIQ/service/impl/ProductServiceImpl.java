package com.PriceIQ.PriceIQ.service.impl;

import com.PriceIQ.PriceIQ.config.CacheProperties;
import com.PriceIQ.PriceIQ.dto.request.EventRequest;
import com.PriceIQ.PriceIQ.dto.request.ProductImageRequest;
import com.PriceIQ.PriceIQ.dto.request.ProductRequest;
import com.PriceIQ.PriceIQ.dto.response.ProductFacetsResponse;
import com.PriceIQ.PriceIQ.dto.response.ProductImageResponse;
import com.PriceIQ.PriceIQ.dto.response.ProductResponse;
import com.PriceIQ.PriceIQ.entity.EventType;
import com.PriceIQ.PriceIQ.entity.Product;
import com.PriceIQ.PriceIQ.entity.ProductAttribute;
import com.PriceIQ.PriceIQ.entity.ProductImage;
import com.PriceIQ.PriceIQ.exception.ResourceNotFoundException;
import com.PriceIQ.PriceIQ.repository.ProductRepository;
import com.PriceIQ.PriceIQ.service.EventService;
import com.PriceIQ.PriceIQ.service.ProductService;
import com.PriceIQ.PriceIQ.service.RedisCacheService;
import com.PriceIQ.PriceIQ.util.UserContextHelper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import com.PriceIQ.PriceIQ.specification.ProductSpecification;
import com.PriceIQ.PriceIQ.specification.ProductSpecification.*;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional
public class ProductServiceImpl implements ProductService {

        private final ProductRepository productRepository;
        private final EventService eventService;
        private final UserContextHelper userContextHelper;

        @Autowired(required = false)
        private RedisCacheService redisCacheService;

        @Autowired(required = false)
        private CacheProperties cacheProperties;

        private static final Set<String> SORTABLE_PROPERTIES = Set.of(
                        "createdAt", "currentPrice", "basePrice", "name", "averageRating", "stockQuantity", "id");

        @Override
        @org.springframework.transaction.annotation.Transactional(readOnly = true)
        public Page<ProductResponse> getAllProducts(
                        int page,
                        int size,
                        String category,
                        List<String> brand,
                        Double minPrice,
                        Double maxPrice,
                        Boolean inStock,
                        String sortBy,
                        String sortDirection) {

                Specification<Product> specification = Specification.where(
                                ProductSpecification.hasCategory(category))
                                .and(ProductSpecification.hasBrands(brand))
                                .and(ProductSpecification.priceGreaterThanOrEqualTo(minPrice))
                                .and(ProductSpecification.priceLessThanOrEqualTo(maxPrice))
                                .and(ProductSpecification.inStock(inStock));

                return productRepository
                                .findAll(specification, buildPageable(page, size, sortBy, sortDirection))
                                .map(this::mapToResponse);
        }

        @Override
        @org.springframework.transaction.annotation.Transactional(readOnly = true)
        public ProductFacetsResponse getFacets() {
                List<ProductFacetsResponse.FacetValue> categories = productRepository.countByCategory()
                                .stream()
                                .map(row -> ProductFacetsResponse.FacetValue.builder()
                                                .value(row.getValue())
                                                .count(row.getTotal())
                                                .build())
                                .toList();

                List<ProductFacetsResponse.FacetValue> brands = productRepository.countByBrand()
                                .stream()
                                .map(row -> ProductFacetsResponse.FacetValue.builder()
                                                .value(row.getValue())
                                                .count(row.getTotal())
                                                .build())
                                .toList();

                ProductRepository.PriceRange range = productRepository.findCurrentPriceRange();
                BigDecimal minPrice = range == null ? null : range.getMinPrice();
                BigDecimal maxPrice = range == null ? null : range.getMaxPrice();

                return ProductFacetsResponse.builder()
                                .categories(categories)
                                .brands(brands)
                                .minPrice(minPrice)
                                .maxPrice(maxPrice)
                                .totalProducts(productRepository.count())
                                .build();
        }

        @Override
        @org.springframework.transaction.annotation.Transactional(readOnly = true)
        public ProductResponse getProductById(Long productId) {
                String cacheKey = "product:detail:" + productId;
                ProductResponse response = null;

                if (redisCacheService != null) {
                        Optional<ProductResponse> cached = redisCacheService.get("product_detail", cacheKey, ProductResponse.class);
                        if (cached.isPresent()) {
                                response = cached.get();
                        }
                }

                if (response == null) {
                        Product product = productRepository.findById(productId)
                                        .orElseThrow(() -> new ResourceNotFoundException("Product not found"));
                        response = mapToResponse(product);
                        if (redisCacheService != null) {
                                long ttlSec = cacheProperties != null ? cacheProperties.getProductTtlSeconds() : 300L;
                                double jitter = cacheProperties != null ? cacheProperties.getJitterRatio() : 0.20;
                                redisCacheService.saveWithJitter(cacheKey, response, Duration.ofSeconds(ttlSec), jitter);
                        }
                }

                // Fire VIEW_PRODUCT event asynchronously so non-critical telemetry does not block product reads
                userContextHelper.getCurrentUserId().ifPresent(userId -> eventService.trackEventAsync(EventRequest.builder()
                                .userId(userId)
                                .productId(productId)
                                .eventType(EventType.PRODUCT_VIEW)
                                .build()));

                return response;
        }

        @Override
        @org.springframework.transaction.annotation.Transactional(readOnly = true)
        public Page<ProductResponse> searchProducts(
                        String keyword,
                        int page,
                        int size,
                        String category,
                        List<String> brand,
                        Double minPrice,
                        Double maxPrice,
                        Boolean inStock,
                        String sortBy,
                        String sortDirection) {

                String trimmed = keyword == null ? "" : keyword.trim();

                // Fire SEARCH event asynchronously so non-critical telemetry does not block search reads
                userContextHelper.getCurrentUserId().ifPresent(userId -> eventService.trackEventAsync(EventRequest.builder()
                                .userId(userId)
                                .eventType(EventType.SEARCH)
                                .searchKeyword(trimmed)
                                .build()));

                Specification<Product> specification = Specification.where(
                                ProductSpecification.hasCategory(category))
                                .and(ProductSpecification.hasBrands(brand))
                                .and(ProductSpecification.priceGreaterThanOrEqualTo(minPrice))
                                .and(ProductSpecification.priceLessThanOrEqualTo(maxPrice))
                                .and(ProductSpecification.inStock(inStock));

                if (!trimmed.isEmpty()) {
                        List<String> terms = Arrays.stream(trimmed.split("\\s+"))
                                        .filter(term -> !term.isBlank())
                                        .toList();
                        specification = specification.and(ProductSpecification.searchAny(terms));
                }

                return productRepository
                                .findAll(specification, buildPageable(page, size, sortBy, sortDirection))
                                .map(this::mapToResponse);
        }

        @Override
        public ProductResponse createProduct(ProductRequest request) {

                List<ProductImage> images = request.getImages() == null ? List.of()
                                : request.getImages()
                                                .stream()
                                                .map(image -> ProductImage.builder()
                                                                .imageUrl(image.getImageUrl())
                                                                .primaryImage(image.getPrimaryImage())
                                                                .displayOrder(image.getDisplayOrder())
                                                                .altText(image.getAltText())
                                                                .build())
                                                .toList();

                Product product = Product.builder()
                                .name(request.getName())
                                .description(request.getDescription())
                                .sku(request.getSku()) // ? what is sku ? idk
                                .brand(request.getBrand())
                                .category(request.getCategory())
                                .basePrice(request.getBasePrice())
                                .currentPrice(request.getCurrentPrice())
                                .active(request.getActive() == null ? Boolean.TRUE : request.getActive())
                                .stockQuantity(request.getStockQuantity())
                                .build();

                images.forEach(image -> image.setProduct(product));
                product.setImages(images);

                return mapToResponse(productRepository.save(product));
        }

        @Override
        public ProductResponse updateProduct(Long productId, ProductRequest request) {

                Product product = productRepository.findById(productId)
                                .orElseThrow(() -> new ResourceNotFoundException("Product not found"));

                product.setName(request.getName());
                product.setDescription(request.getDescription());
                product.setBrand(request.getBrand());
                product.setCategory(request.getCategory());
                if (request.getBasePrice() != null) product.setBasePrice(request.getBasePrice());
                if (request.getCurrentPrice() != null) product.setCurrentPrice(request.getCurrentPrice());
                if (request.getStockQuantity() != null) product.setStockQuantity(request.getStockQuantity());
                if (request.getActive() != null) product.setActive(request.getActive());

                ProductResponse saved = mapToResponse(productRepository.save(product));
                evictProductCache(productId);
                return saved;
        }

        @Override
        public void deleteProduct(Long productId) {
                productRepository.deleteById(productId);
                evictProductCache(productId);
        }

        private Pageable buildPageable(int page, int size, String sortBy, String sortDirection) {
                int safePage = Math.max(page, 0);
                int safeSize = Math.min(Math.max(size, 1), 100);
                String property = sortBy != null && SORTABLE_PROPERTIES.contains(sortBy)
                                ? sortBy
                                : "createdAt";
                Sort.Direction direction = "asc".equalsIgnoreCase(sortDirection)
                                ? Sort.Direction.ASC
                                : Sort.Direction.DESC;
                // Tie-break on id so rows with equal sort values (for example, products
                // seeded with the same createdAt) do not drift between pages.
                Sort sort = Sort.by(direction, property);
                if (!"id".equals(property)) {
                        sort = sort.and(Sort.by(direction, "id"));
                }
                return PageRequest.of(safePage, safeSize, sort);
        }

        private void evictProductCache(Long productId) {
                if (redisCacheService != null) {
                        redisCacheService.delete("product:detail:" + productId);
                        redisCacheService.deleteByPrefix("recommendations:trending:");
                }
        }

        private ProductResponse mapToResponse(Product product) {

                List<ProductImageResponse> images = product.getImages() == null
                                ? List.of()
                                : product.getImages()
                                                .stream()
                                                .map(image -> ProductImageResponse.builder()
                                                                .id(image.getId())
                                                                .imageUrl(image.getImageUrl())
                                                                .primaryImage(image.getPrimaryImage())
                                                                .displayOrder(image.getDisplayOrder())
                                                                .altText(image.getAltText())
                                                                .build())
                                                .toList();

                java.util.Map<String, String> attributes = (product.getAttributes() == null || product.getAttributes().isEmpty())
                                ? null
                                : product.getAttributes().stream()
                                                .collect(java.util.stream.Collectors.toMap(
                                                                com.PriceIQ.PriceIQ.entity.ProductAttribute::getAttributeName,
                                                                com.PriceIQ.PriceIQ.entity.ProductAttribute::getAttributeValue,
                                                                (a, b) -> b));

                return ProductResponse.builder()
                                .id(product.getId())
                                .name(product.getName())
                                .description(product.getDescription())
                                .sku(product.getSku())
                                .brand(product.getBrand())
                                .category(product.getCategory())
                                .basePrice(product.getBasePrice())
                                .currentPrice(product.getCurrentPrice())
                                .stockQuantity(product.getStockQuantity())
                                .active(product.getActive() != null ? product.getActive() : Boolean.TRUE)
                                .averageRating(product.getAverageRating())
                                .totalReviews(product.getTotalReviews())
                                .images(images)
                                .attributes(attributes)
                                .build();

                // why we are not sending image URL to reponce ?
                // ? because we are storing the image URL in image DB and we are not storing the
                // image URL in current DB.
                // to get image URL we need do is call image DB API and get the image URL.
                // How we call image URL ?
                // ? we call api by List<pImage> =
                // imageDBService.getImagesByProductId(product.getId());
                // ? then we map the image URL to the response.
                // ? List<String> imageUrls =
                // imageDBService.getImagesByProductId(product.getId())
                // ? .stream()
                // ? .map(pImage::getImageUrl)
                // ? .collect(Collectors.toList());
                // ? response.setImageUrls(imageUrls);
        }
}