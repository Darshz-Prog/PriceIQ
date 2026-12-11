package com.PriceIQ.PriceIQ.service;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class ProductSearchBenchmarkTest {

    private static final Pattern EXEC_TIME_PATTERN = Pattern.compile("Execution Time:\\s*([0-9.]+)\\s*ms");

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void benchmark100kProducts_ExplainAnalyzeBeforeAndAfter() {
        // Seed 100,000 synthetic products inside the rolled-back test transaction
        jdbcTemplate.update("""
                INSERT INTO products (
                    active, average_rating, base_price, brand, category,
                    current_price, description, name, sku, stock_quantity, total_reviews, version
                )
                SELECT
                    true,
                    4.2,
                    100.00 + (g % 500),
                    CASE (g % 5)
                        WHEN 0 THEN 'Apple'
                        WHEN 1 THEN 'Samsung'
                        WHEN 2 THEN 'Sony'
                        WHEN 3 THEN 'Nike'
                        ELSE 'Logitech'
                    END,
                    CASE (g % 4)
                        WHEN 0 THEN 'Electronics'
                        WHEN 1 THEN 'Footwear'
                        WHEN 2 THEN 'Accessories'
                        ELSE 'Smartphones'
                    END,
                    90.00 + (g % 500),
                    'High performance product number ' || g || ' with wireless connectivity and warranty',
                    CASE WHEN g % 500 = 0 THEN 'iPhone 15 Pro Max Edition ' || g
                         ELSE 'Generic Benchmark Item ' || g END,
                    'BENCH-SKU-' || g || '-' || substr(md5(g::text), 1, 8),
                    25,
                    10,
                    0
                FROM generate_series(1, 100000) AS g
                """);

        jdbcTemplate.execute("ANALYZE products");

        // BEFORE: unindexed UPPER(name) LIKE '%iphone%'
        List<String> beforePlan = jdbcTemplate.queryForList("""
                EXPLAIN (ANALYZE, BUFFERS)
                SELECT id, name, brand, category, current_price
                FROM products
                WHERE UPPER(name) LIKE UPPER('%iphone%')
                ORDER BY id ASC
                LIMIT 10
                """, String.class);

        // AFTER: PostgreSQL Full-Text Search (GIN tsvector) + pg_trgm (GIN gin_trgm_ops)
        List<String> afterPlan = jdbcTemplate.queryForList("""
                EXPLAIN (ANALYZE, BUFFERS)
                SELECT id, name, brand, category, current_price
                FROM products
                WHERE (search_vector @@ websearch_to_tsquery('english', 'iphone')
                       OR name ILIKE '%iphone%')
                ORDER BY ts_rank(search_vector, websearch_to_tsquery('english', 'iphone')) DESC, id ASC
                LIMIT 10
                """, String.class);

        double beforeMs = extractExecTimeMs(beforePlan);
        double afterMs = extractExecTimeMs(afterPlan);

        System.out.println("=== SEARCH_BENCHMARK_BEFORE (100k rows) ===");
        beforePlan.forEach(System.out::println);
        System.out.println("=== SEARCH_BENCHMARK_AFTER (100k rows) ===");
        afterPlan.forEach(System.out::println);
        System.out.printf("SEARCH_BENCHMARK_SUMMARY beforeMs=%.3f afterMs=%.3f speedup=%.2fx%n",
                beforeMs, afterMs, beforeMs / Math.max(0.001, afterMs));

        assertTrue(afterMs < beforeMs, "Indexed FTS+trigram query must be faster than sequential scan");
    }

    private double extractExecTimeMs(List<String> planLines) {
        for (String line : planLines) {
            Matcher m = EXEC_TIME_PATTERN.matcher(line);
            if (m.find()) {
                return Double.parseDouble(m.group(1));
            }
        }
        return -1.0;
    }
}
