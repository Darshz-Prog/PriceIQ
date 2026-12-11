package com.PriceIQ.PriceIQ.integration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class DatabaseInvariantsIntegrationTest extends AbstractPostgresKafkaIntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void postgresRejectsNegativeStockAndBelowFloorPriceAndDuplicateReviewAndPartialIndexExists() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);

        Long userId = jdbcTemplate.queryForObject("""
                INSERT INTO users (account_non_locked, email, enabled, first_name, last_name, password, role)
                VALUES (true, ?, true, 'Inv', 'Tester', 'pw', 'USER')
                RETURNING id
                """, Long.class, "inv_" + suffix + "@test.com");

        Long productId = jdbcTemplate.queryForObject("""
                INSERT INTO products (active, average_rating, base_price, brand, category, current_price, min_price, max_price, name, sku, stock_quantity, total_reviews)
                VALUES (true, 0.0, 100.00, 'Brand', 'Cat', 100.00, 60.00, 200.00, 'Invariant Product', ?, 10, 0)
                RETURNING id
                """, Long.class, "SKU-INV-" + suffix);

        // 1. CHECK (stock_quantity >= 0) enforced by PostgreSQL
        assertThrows(DataIntegrityViolationException.class, () ->
                jdbcTemplate.update("UPDATE products SET stock_quantity = -1 WHERE id = ?", productId));

        // 2. Price floor constraint enforced by PostgreSQL
        assertThrows(DataIntegrityViolationException.class, () ->
                jdbcTemplate.update("UPDATE products SET current_price = 50.00 WHERE id = ?", productId));

        // 3. Unique (user_id, product_id) on reviews enforced by PostgreSQL
        jdbcTemplate.update("""
                INSERT INTO reviews (rating, comment, verified_purchase, product_id, user_id)
                VALUES (5, 'Great', true, ?, ?)
                """, productId, userId);

        assertThrows(DataIntegrityViolationException.class, () ->
                jdbcTemplate.update("""
                        INSERT INTO reviews (rating, comment, verified_purchase, product_id, user_id)
                        VALUES (4, 'Duplicate review', true, ?, ?)
                        """, productId, userId));

        // 4. Partial index for active products with available stock exists
        Integer idxCount = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM pg_indexes
                WHERE tablename = 'products'
                  AND indexname = 'idx_products_active_in_stock'
                  AND indexdef ILIKE '%WHERE ((active = true) AND (stock_quantity > 0))%'
                """, Integer.class);
        assertEquals(1, idxCount);

        // 5. Unique order idempotency key per user enforced by PostgreSQL
        jdbcTemplate.update("""
                INSERT INTO orders (city, country, discount_amount, order_number, order_status, postal_code, shipping_address, shipping_charge, state, subtotal, tax_amount, total_amount, user_id, idempotency_key)
                VALUES ('C', 'IN', 0, ?, 'PENDING', '560001', 'Addr', 0, 'KA', 100, 0, 100, ?, 'order-idem-1')
                """, "ORD-INV-1-" + suffix, userId);

        assertThrows(DataIntegrityViolationException.class, () ->
                jdbcTemplate.update("""
                        INSERT INTO orders (city, country, discount_amount, order_number, order_status, postal_code, shipping_address, shipping_charge, state, subtotal, tax_amount, total_amount, user_id, idempotency_key)
                        VALUES ('C', 'IN', 0, ?, 'PENDING', '560001', 'Addr', 0, 'KA', 100, 0, 100, ?, 'order-idem-1')
                        """, "ORD-INV-2-" + suffix, userId));
    }
}
