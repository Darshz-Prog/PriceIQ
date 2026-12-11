package com.PriceIQ.PriceIQ.repository;

import com.PriceIQ.PriceIQ.entity.Product;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ProductRepository extends JpaRepository<Product, Long>, JpaSpecificationExecutor<Product> {

    Optional<Product> findBySku(String sku);

    List<Product> findByCategory(String category);

    @Query("""
            SELECT p.category AS value, COUNT(p) AS total
            FROM Product p
            GROUP BY p.category
            ORDER BY LOWER(p.category) ASC
            """)
    List<FacetCount> countByCategory();

    @Query("""
            SELECT p.brand AS value, COUNT(p) AS total
            FROM Product p
            GROUP BY p.brand
            ORDER BY LOWER(p.brand) ASC
            """)
    List<FacetCount> countByBrand();

    @Query("SELECT MIN(p.currentPrice) AS minPrice, MAX(p.currentPrice) AS maxPrice FROM Product p")
    PriceRange findCurrentPriceRange();

    interface FacetCount {
        String getValue();

        Long getTotal();
    }

    interface PriceRange {
        java.math.BigDecimal getMinPrice();

        java.math.BigDecimal getMaxPrice();
    }

    List<Product> findByBrand(String brand);

    List<Product> findByActiveTrue();

    List<Product> findByCategoryAndActiveTrue(String category);

    /**
     * Returns active, purchasable products in a category.
     * Used by similar-products and FBT fallback to avoid N+1 filtering.
     */
    List<Product> findByCategoryAndActiveTrueAndStockQuantityGreaterThan(String category, int minStock);

    org.springframework.data.domain.Page<Product> findByNameContainingIgnoreCase(String keyword, org.springframework.data.domain.Pageable pageable);

    @Query(
            value = """
                    SELECT * FROM products p
                    WHERE (p.search_vector @@ websearch_to_tsquery('english', :keyword)
                           OR p.name ILIKE '%' || :keyword || '%')
                    ORDER BY ts_rank(p.search_vector, websearch_to_tsquery('english', :keyword)) DESC, p.id ASC
                    """,
            countQuery = """
                    SELECT COUNT(*) FROM products p
                    WHERE (p.search_vector @@ websearch_to_tsquery('english', :keyword)
                           OR p.name ILIKE '%' || :keyword || '%')
                    """,
            nativeQuery = true
    )
    org.springframework.data.domain.Page<Product> searchFullTextAndTrigram(
            @Param("keyword") String keyword,
            org.springframework.data.domain.Pageable pageable);

    @Modifying(flushAutomatically = true)
    @Query("UPDATE Product p SET p.stockQuantity = p.stockQuantity - :qty, p.version = p.version + 1 " +
           "WHERE p.id = :productId AND p.active = true AND p.stockQuantity >= :qty")
    int deductStockAtomically(@Param("productId") Long productId, @Param("qty") int qty);
}