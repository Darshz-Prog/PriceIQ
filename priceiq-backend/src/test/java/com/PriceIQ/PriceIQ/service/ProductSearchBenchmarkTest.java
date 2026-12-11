package com.PriceIQ.PriceIQ.service;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class ProductSearchBenchmarkTest {

    private static final Pattern EXEC_TIME_PATTERN = Pattern.compile("Execution Time:\\s*([0-9.]+)\\s*ms");

    private static final int MEASURED_RUNS = 3;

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

        // BEFORE: unindexed UPPER(name) LIKE '%iphone%'.
        // Deliberately no ORDER BY id / LIMIT here: with LIMIT the planner can walk
        // products_pkey and stop after 10 hits, so the comparison would measure
        // "pkey order + early exit" (fast) against "index + relevance sort" (slower)
        // instead of sequential scan against indexed search.
        String beforeSql = """
                EXPLAIN (ANALYZE, BUFFERS)
                SELECT id, name, brand, category, current_price
                FROM products
                WHERE UPPER(name) LIKE UPPER('%iphone%')
                """;

        // AFTER: PostgreSQL Full-Text Search (GIN tsvector) + pg_trgm (GIN gin_trgm_ops)
        // over the same predicate, returning the same 200 rows as the scan above.
        String afterSql = """
                EXPLAIN (ANALYZE, BUFFERS)
                SELECT id, name, brand, category, current_price
                FROM products
                WHERE (search_vector @@ websearch_to_tsquery('english', 'iphone')
                       OR name ILIKE '%iphone%')
                """;

        // The query shape the application actually runs: top 10 by relevance.
        String productionSql = """
                EXPLAIN (ANALYZE, BUFFERS)
                SELECT id, name, brand, category, current_price
                FROM products
                WHERE (search_vector @@ websearch_to_tsquery('english', 'iphone')
                       OR name ILIKE '%iphone%')
                ORDER BY ts_rank(search_vector, websearch_to_tsquery('english', 'iphone')) DESC, id ASC
                LIMIT 10
                """;

        // Warm shared buffers and the plan cache before sampling.
        List.of(beforeSql, afterSql, productionSql).forEach(sql -> jdbcTemplate.queryForList(sql, String.class));

        PlanRun before = measure(beforeSql);
        PlanRun after = measure(afterSql);
        PlanRun production = measure(productionSql);

        System.out.println("=== SEARCH_BENCHMARK_BEFORE (100k rows, sequential scan) ===");
        before.plan().forEach(System.out::println);
        System.out.println("=== SEARCH_BENCHMARK_AFTER (100k rows, GIN FTS + trigram) ===");
        after.plan().forEach(System.out::println);
        System.out.println("=== SEARCH_BENCHMARK_PRODUCTION (top 10 by relevance) ===");
        production.plan().forEach(System.out::println);
        System.out.printf(
                "SEARCH_BENCHMARK_SUMMARY beforeMs=%.3f afterMs=%.3f speedup=%.2fx productionMs=%.3f%n",
                before.medianMs(),
                after.medianMs(),
                before.medianMs() / Math.max(0.001, after.medianMs()),
                production.medianMs());

        // Plan shape is deterministic; timings are not, so assert both.
        assertTrue(
                before.plan().stream().anyMatch(line -> line.contains("Seq Scan on products")),
                "The unindexed predicate should fall back to a sequential scan");
        assertTrue(usesGinSearchIndex(after.plan()),
                "The indexed search should use the GIN FTS/trigram indexes");
        assertTrue(usesGinSearchIndex(production.plan()),
                "The production relevance query should use the GIN FTS/trigram indexes");
        assertTrue(
                after.medianMs() * 2 < before.medianMs(),
                () -> String.format(
                        "Indexed search should be at least 2x faster than the sequential scan, but before=%.3fms after=%.3fms",
                        before.medianMs(), after.medianMs()));
    }

    /** Runs the same EXPLAIN ANALYZE a few times and returns the last plan plus the median execution time. */
    private PlanRun measure(String sql) {
        List<String> plan = List.of();
        double[] samples = new double[MEASURED_RUNS];
        for (int run = 0; run < MEASURED_RUNS; run++) {
            plan = jdbcTemplate.queryForList(sql, String.class);
            samples[run] = extractExecTimeMs(plan);
        }
        Arrays.sort(samples);
        return new PlanRun(plan, samples[MEASURED_RUNS / 2]);
    }

    private boolean usesGinSearchIndex(List<String> plan) {
        return plan.stream().anyMatch(line ->
                line.contains("idx_products_search_vector") || line.contains("idx_products_name_trgm"));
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

    private record PlanRun(List<String> plan, double medianMs) {
    }
}
