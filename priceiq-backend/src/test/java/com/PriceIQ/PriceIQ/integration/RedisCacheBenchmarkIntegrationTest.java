package com.PriceIQ.PriceIQ.integration;

import com.PriceIQ.PriceIQ.entity.Product;
import com.PriceIQ.PriceIQ.entity.ProductStatistic;
import com.PriceIQ.PriceIQ.repository.ProductRepository;
import com.PriceIQ.PriceIQ.repository.ProductStatisticRepository;
import com.PriceIQ.PriceIQ.service.ProductService;
import com.PriceIQ.PriceIQ.service.RecommendationService;
import com.PriceIQ.PriceIQ.service.RedisCacheService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@Tag("benchmark")
class RedisCacheBenchmarkIntegrationTest extends AbstractPostgresKafkaIntegrationTest {

    static final GenericContainer<?> redis = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);

    static {
        redis.start();
    }

    @DynamicPropertySource
    static void configureRedis(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", redis::getHost);
        registry.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
    }

    @Autowired private ProductRepository productRepository;
    @Autowired private ProductStatisticRepository productStatisticRepository;
    @Autowired private ProductService productService;
    @Autowired private RecommendationService recommendationService;
    @Autowired private RedisCacheService redisCacheService;
    @Autowired private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    @Test
    void benchmarkP95LatencyAndThroughputBeforeAndAfterRedisCache() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        // Seed 5,000 products + statistics so DB trending/detail queries reflect realistic table scan/index cost
        jdbcTemplate.update("""
                INSERT INTO products (
                    active, average_rating, base_price, brand, category,
                    current_price, description, name, sku, stock_quantity, total_reviews, version
                )
                SELECT
                    true, 4.2, 100.00 + (g % 200), 'BrandR', 'Electronics',
                    90.00 + (g % 200), 'Benchmark item', 'Cache Bench Product ' || g,
                    'SKU-CACHE-' || ? || '-' || g, 50, 10, 0
                FROM generate_series(1, 5000) AS g
                """, suffix);

        jdbcTemplate.update("""
                INSERT INTO product_statistics (product_id, view_count, cart_count, purchase_count)
                SELECT id, (id % 500) + 10, (id % 50) + 1, (id % 20)
                FROM products
                WHERE sku LIKE 'SKU-CACHE-' || ? || '-%'
                ON CONFLICT (product_id) DO NOTHING
                """, suffix);

        Long targetProductId = jdbcTemplate.queryForObject(
                "SELECT id FROM products WHERE sku = ?",
                Long.class,
                "SKU-CACHE-" + suffix + "-1");
        assertNotNull(targetProductId);

        final int warmup = 50;
        final int iterations = 500;

        // Warmup (50 iterations to warm JIT, connection pools, and serialization)
        for (int i = 0; i < warmup; i++) {
            productService.getProductById(targetProductId);
            recommendationService.getTrendingProducts(10);
        }

        // BEFORE: Force DB reads on every iteration by evicting before each call
        long[] dbLatenciesNs = new long[iterations];
        long dbStartAll = System.nanoTime();
        for (int i = 0; i < iterations; i++) {
            redisCacheService.delete("product:detail:" + targetProductId);
            redisCacheService.delete("recommendations:trending:10");
            long t0 = System.nanoTime();
            productService.getProductById(targetProductId);
            recommendationService.getTrendingProducts(10);
            dbLatenciesNs[i] = System.nanoTime() - t0;
        }
        long dbTotalNs = System.nanoTime() - dbStartAll;

        // AFTER: Warm cache once, then serve all iterations from Redis
        productService.getProductById(targetProductId);
        recommendationService.getTrendingProducts(10);

        long[] cacheLatenciesNs = new long[iterations];
        long cacheStartAll = System.nanoTime();
        for (int i = 0; i < iterations; i++) {
            long t0 = System.nanoTime();
            productService.getProductById(targetProductId);
            recommendationService.getTrendingProducts(10);
            cacheLatenciesNs[i] = System.nanoTime() - t0;
        }
        long cacheTotalNs = System.nanoTime() - cacheStartAll;

        double dbP95Ms = percentile95Ms(dbLatenciesNs);
        double cacheP95Ms = percentile95Ms(cacheLatenciesNs);
        double dbRps = (iterations * 2.0) / (dbTotalNs / 1_000_000_000.0);
        double cacheRps = (iterations * 2.0) / (cacheTotalNs / 1_000_000_000.0);

        System.out.printf(
                "REDIS_BENCHMARK_RESULT iterations=%d | DB_ONLY p95=%.3fms reqPerSec=%.1f | REDIS_CACHE p95=%.3fms reqPerSec=%.1f%n",
                iterations, dbP95Ms, dbRps, cacheP95Ms, cacheRps);

        assertTrue(cacheP95Ms < dbP95Ms, "Redis cache p95 latency must be lower than DB-only p95");
        assertTrue(cacheRps > dbRps, "Redis cache throughput must exceed DB-only throughput");
    }

    private static double percentile95Ms(long[] latenciesNs) {
        long[] copy = Arrays.copyOf(latenciesNs, latenciesNs.length);
        Arrays.sort(copy);
        int idx = (int) Math.ceil(0.95 * copy.length) - 1;
        return copy[Math.max(0, Math.min(idx, copy.length - 1))] / 1_000_000.0;
    }
}
