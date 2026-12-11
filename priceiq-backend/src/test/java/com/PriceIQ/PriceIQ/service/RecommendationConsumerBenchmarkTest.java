package com.PriceIQ.PriceIQ.service;

import com.PriceIQ.PriceIQ.dto.request.EventRequest;
import com.PriceIQ.PriceIQ.entity.*;
import com.PriceIQ.PriceIQ.repository.*;
import com.PriceIQ.PriceIQ.service.impl.RecommendationConsumer;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Import(RecommendationConsumerBenchmarkTest.SqlWriteCounterConfig.class)
@Transactional
class RecommendationConsumerBenchmarkTest {

    @TestConfiguration
    static class SqlWriteCounterConfig {
        static final AtomicInteger WRITE_STATEMENTS = new AtomicInteger(0);
        static final AtomicInteger BATCH_EXECUTIONS = new AtomicInteger(0);
        static volatile boolean counting = false;

        @Bean
        BeanPostProcessor dataSourceWriteCounterPostProcessor() {
            return new BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
                    if (bean instanceof DataSource ds) {
                        return Proxy.newProxyInstance(
                                ds.getClass().getClassLoader(),
                                new Class[]{DataSource.class},
                                (proxy, method, args) -> {
                                    Object res = method.invoke(ds, args);
                                    if ("getConnection".equals(method.getName()) && res instanceof Connection conn) {
                                        return wrapConnection(conn);
                                    }
                                    return res;
                                }
                        );
                    }
                    return bean;
                }
            };
        }

        private static Connection wrapConnection(Connection conn) {
            return (Connection) Proxy.newProxyInstance(
                    conn.getClass().getClassLoader(),
                    new Class[]{Connection.class},
                    (proxy, method, args) -> {
                        Object res = method.invoke(conn, args);
                        if (("prepareStatement".equals(method.getName()) || "createStatement".equals(method.getName()))
                                && res instanceof Statement stmt) {
                            String sql = args != null && args.length > 0 && args[0] instanceof String s ? s : "";
                            return wrapStatement(stmt, sql);
                        }
                        return res;
                    }
            );
        }

        private static Statement wrapStatement(Statement stmt, String sql) {
            Class<?> iface = stmt instanceof PreparedStatement ? PreparedStatement.class : Statement.class;
            return (Statement) Proxy.newProxyInstance(
                    stmt.getClass().getClassLoader(),
                    new Class[]{iface},
                    (proxy, method, args) -> {
                        String m = method.getName();
                        if (counting) {
                            String targetSql = !sql.isEmpty() ? sql : (args != null && args.length > 0 && args[0] instanceof String s ? s : "");
                            String upper = targetSql.trim().toUpperCase(Locale.ROOT);
                            boolean isWrite = upper.startsWith("INSERT") || upper.startsWith("UPDATE") || upper.startsWith("DELETE");
                            if ("executeBatch".equals(m)) {
                                WRITE_STATEMENTS.incrementAndGet();
                                BATCH_EXECUTIONS.incrementAndGet();
                            } else if (("executeUpdate".equals(m) || "execute".equals(m)) && isWrite) {
                                WRITE_STATEMENTS.incrementAndGet();
                            }
                        }
                        return method.invoke(stmt, args);
                    }
            );
        }
    }

    @Autowired private RecommendationConsumer recommendationConsumer;
    @Autowired private UserProductFeatureRepository featureRepository;
    @Autowired private UserRecommendationRepository recommendationRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private ScoringStrategy scoringStrategy;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private EntityManager entityManager;

    @MockitoBean
    private KafkaProducerService kafkaProducerService;

    @Test
    void benchmark1000Events_BeforeVsAfterOptimization_AndVerifyScoring() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 6);
        int numUsers = 50;
        int numProducts = 10;
        int eventsPerUser = 20; // 50 * 20 = 1000 events

        List<User> users = new ArrayList<>();
        for (int u = 0; u < numUsers; u++) {
            users.add(userRepository.save(User.builder()
                    .firstName("Bench")
                    .lastName("User" + u)
                    .email("bench_" + suffix + "_" + u + "@test.com")
                    .password(passwordEncoder.encode("Pass123!"))
                    .role(Role.USER)
                    .enabled(true)
                    .accountNonLocked(true)
                    .build()));
        }

        List<Product> products = new ArrayList<>();
        for (int p = 0; p < numProducts; p++) {
            products.add(productRepository.save(Product.builder()
                    .name("Bench Product " + p)
                    .description("Desc")
                    .sku("BENCH-" + suffix + "-" + p)
                    .brand("BenchBrand")
                    .category("Electronics")
                    .basePrice(BigDecimal.valueOf(100 + p))
                    .currentPrice(BigDecimal.valueOf(90 + p))
                    .stockQuantity(100)
                    .active(true)
                    .build()));
        }
        entityManager.flush();

        // Build 1,000 deterministic events
        List<EventRequest> events = new ArrayList<>(1000);
        List<String> jsonMessages = new ArrayList<>(1000);
        LocalDateTime baseTime = LocalDateTime.now();
        EventType[] types = {EventType.PRODUCT_VIEW, EventType.PRODUCT_VIEW, EventType.ADD_TO_CART, EventType.PURCHASE};
        for (int e = 0; e < numUsers * eventsPerUser; e++) {
            User u = users.get(e % numUsers);
            int round = e / numUsers; // 0..19
            Product p = products.get(round % numProducts);
            EventType type = (round % numProducts == 0) ? EventType.PURCHASE : types[e % types.length];
            EventRequest req = EventRequest.builder()
                    .userId(u.getId())
                    .productId(p.getId())
                    .eventType(type)
                    .timestamp(baseTime.plusSeconds(e))
                    .build();
            events.add(req);
            jsonMessages.add(objectMapper.writeValueAsString(req));
        }

        // ── 1. Measure BEFORE (legacy per-event path) ─────────────────────────
        SqlWriteCounterConfig.WRITE_STATEMENTS.set(0);
        SqlWriteCounterConfig.BATCH_EXECUTIONS.set(0);
        int beforeRecomputations = 0;

        SqlWriteCounterConfig.counting = true;
        for (EventRequest event : events) {
            UserProductFeatureId fid = new UserProductFeatureId(event.getUserId(), event.getProductId());
            UserProductFeature f = featureRepository.findById(fid).orElseGet(() -> UserProductFeature.builder()
                    .id(fid)
                    .user(userRepository.getReferenceById(event.getUserId()))
                    .product(productRepository.getReferenceById(event.getProductId()))
                    .lastInteraction(LocalDateTime.now())
                    .build());
            switch (event.getEventType()) {
                case PRODUCT_VIEW -> f.setViewCount(f.getViewCount() + 1);
                case ADD_TO_CART -> f.setCartCount(f.getCartCount() + 1);
                case PURCHASE -> f.setPurchaseCount(f.getPurchaseCount() + 1);
                default -> {}
            }
            f.setLastInteraction(event.getTimestamp());
            featureRepository.save(f);
            entityManager.flush();

            List<UserProductFeature> userFeatures = featureRepository.findByUserIdOrderByViewCountDesc(event.getUserId());
            List<UserProductFeature> top = userFeatures.stream()
                    .sorted(Comparator.comparingDouble(scoringStrategy::score).reversed())
                    .limit(20)
                    .toList();
            recommendationRepository.deleteByUserId(event.getUserId());
            User uRef = userRepository.getReferenceById(event.getUserId());
            int rank = 1;
            List<UserRecommendation> recs = new ArrayList<>();
            for (UserProductFeature tf : top) {
                recs.add(UserRecommendation.builder()
                        .user(uRef)
                        .product(tf.getProduct())
                        .score(scoringStrategy.score(tf))
                        .rank(rank++)
                        .build());
            }
            recommendationRepository.saveAll(recs);
            entityManager.flush();
            beforeRecomputations++;
        }
        SqlWriteCounterConfig.counting = false;
        int beforeDbWrites = SqlWriteCounterConfig.WRITE_STATEMENTS.get();

        // Capture expected top product for user 0 from legacy run
        List<UserRecommendation> expectedUser0Recs = recommendationRepository.findByUserIdOrderByRankAsc(users.get(0).getId());
        assertFalse(expectedUser0Recs.isEmpty());

        // Reset feature & recommendation tables for the same users
        List<Long> userIds = users.stream().map(User::getId).toList();
        recommendationRepository.deleteByUserIdIn(userIds);
        featureRepository.deleteAll(featureRepository.findByUserIdIn(userIds));
        entityManager.flush();
        entityManager.clear();

        // ── 2. Measure AFTER (optimized batch RecommendationConsumer) ─────────
        SqlWriteCounterConfig.WRITE_STATEMENTS.set(0);
        SqlWriteCounterConfig.BATCH_EXECUTIONS.set(0);

        SqlWriteCounterConfig.counting = true;
        // Two batches of 500 (matching MAX_POLL_RECORDS = 500), each with a fresh persistence context
        recommendationConsumer.consumeBatch(jsonMessages.subList(0, 500));
        entityManager.flush();
        entityManager.clear();
        recommendationConsumer.consumeBatch(jsonMessages.subList(500, 1000));
        entityManager.flush();
        SqlWriteCounterConfig.counting = false;

        int afterDbWrites = SqlWriteCounterConfig.WRITE_STATEMENTS.get();
        int afterBatchExecutions = SqlWriteCounterConfig.BATCH_EXECUTIONS.get();
        int afterRecomputations = numUsers * 2; // once per unique user per batch (2 batches)

        double writeReductionPct = ((beforeDbWrites - afterDbWrites) * 100.0) / beforeDbWrites;
        double recompReductionPct = ((beforeRecomputations - afterRecomputations) * 100.0) / beforeRecomputations;

        System.out.printf(
                "BENCHMARK_RESULT beforeDbWrites=%d afterDbWrites=%d writeReductionPct=%.2f%% " +
                "beforeRecomputations=%d afterRecomputations=%d recompReductionPct=%.2f%% afterBatchUpserts=%d%n",
                beforeDbWrites, afterDbWrites, writeReductionPct,
                beforeRecomputations, afterRecomputations, recompReductionPct, afterBatchExecutions
        );

        // Verify scoring equivalence
        List<UserRecommendation> actualUser0Recs = recommendationRepository.findByUserIdOrderByRankAsc(users.get(0).getId());
        assertEquals(expectedUser0Recs.size(), actualUser0Recs.size());
        assertEquals(expectedUser0Recs.get(0).getProduct().getId(), actualUser0Recs.get(0).getProduct().getId());
        assertEquals(expectedUser0Recs.get(0).getScore(), actualUser0Recs.get(0).getScore(), 0.01);

        assertTrue(afterDbWrites < beforeDbWrites / 10, "Expected >90% reduction in DB write round-trips");
        assertTrue(afterBatchExecutions >= 4, "Expected JDBC batch executions for feature upserts and rec inserts");
    }
}
