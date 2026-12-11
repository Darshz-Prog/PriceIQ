package com.PriceIQ.PriceIQ.service.impl;

import com.PriceIQ.PriceIQ.config.DynamicPricingProperties;
import com.PriceIQ.PriceIQ.dto.event.PriceChangedEvent;
import com.PriceIQ.PriceIQ.dto.request.ManualPriceUpdateRequest;
import com.PriceIQ.PriceIQ.dto.request.PricingWeightsRequest;
import com.PriceIQ.PriceIQ.dto.response.BatchPricingResponse;
import com.PriceIQ.PriceIQ.dto.response.PriceHistoryResponse;
import com.PriceIQ.PriceIQ.entity.PriceHistory;
import com.PriceIQ.PriceIQ.entity.PricingWeight;
import com.PriceIQ.PriceIQ.entity.Product;
import com.PriceIQ.PriceIQ.entity.ProductStatistic;
import com.PriceIQ.PriceIQ.exception.InvalidRequestException;
import com.PriceIQ.PriceIQ.exception.ResourceNotFoundException;
import com.PriceIQ.PriceIQ.repository.PriceHistoryRepository;
import com.PriceIQ.PriceIQ.repository.PricingWeightRepository;
import com.PriceIQ.PriceIQ.repository.ProductRepository;
import com.PriceIQ.PriceIQ.repository.ProductStatisticRepository;
import com.PriceIQ.PriceIQ.service.DynamicPricingStrategy;
import com.PriceIQ.PriceIQ.service.PricingAlgorithmService;
import com.PriceIQ.PriceIQ.service.RedisCacheService;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional
public class PricingAlgorithmServiceImpl implements PricingAlgorithmService {

    private static final String PRICE_EVENTS_TOPIC = "price-events";

    private final ProductRepository productRepository;
    private final ProductStatisticRepository productStatisticRepository;
    private final PricingWeightRepository pricingWeightRepository;
    private final PriceHistoryRepository priceHistoryRepository;
    private final DynamicPricingStrategy pricingStrategy;
    private final DynamicPricingProperties pricingProperties;
    private final OutboxService outboxService;
    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final PlatformTransactionManager transactionManager;

    @Autowired(required = false)
    private RedisCacheService redisCacheService;

    @Override
    @Transactional(readOnly = true)
    public BigDecimal getDynamicPrice(Long productId, Long userId) {
        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found"));
        return computeBoundedDynamicPrice(product, 1.0);
    }

    @Override
    public PriceHistoryResponse applyDynamicPricing(Long productId, String reason, double seasonalityFactor) {
        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found"));

        BigDecimal oldPrice = product.getCurrentPrice();
        BigDecimal newPrice = computeBoundedDynamicPrice(product, seasonalityFactor);
        String resolvedReason = (reason != null && !reason.isBlank())
                ? reason
                : "Dynamic pricing adjustment (" + pricingStrategy.getStrategyName() + ")";

        return persistPriceChange(product, oldPrice, newPrice, resolvedReason, "SYSTEM", pricingStrategy.getStrategyName());
    }

    @Override
    public PriceHistoryResponse updateManualPrice(Long productId, ManualPriceUpdateRequest request) {
        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found"));

        BigDecimal floor = resolveFloor(product);
        BigDecimal ceiling = resolveCeiling(product);
        BigDecimal newPrice = request.getNewPrice().setScale(2, RoundingMode.HALF_UP);

        if (newPrice.compareTo(floor) < 0) {
            throw new InvalidRequestException("New price " + newPrice + " is below price floor " + floor);
        }
        if (newPrice.compareTo(ceiling) > 0) {
            throw new InvalidRequestException("New price " + newPrice + " exceeds price ceiling " + ceiling);
        }

        String changedBy = (request.getChangedBy() != null && !request.getChangedBy().isBlank())
                ? request.getChangedBy()
                : "ADMIN";

        return persistPriceChange(product, product.getCurrentPrice(), newPrice, request.getReason(), changedBy, "MANUAL");
    }

    @Override
    @Transactional(readOnly = true)
    public List<PriceHistoryResponse> getPriceHistory(Long productId) {
        return priceHistoryRepository.findByProductIdOrderByCreatedAtDesc(productId)
                .stream()
                .map(this::mapToResponse)
                .toList();
    }

    @Override
    public void updatePricingWeights(PricingWeightsRequest request) {
        PricingWeight weights = pricingWeightRepository.findByActiveTrue()
                .orElseGet(() -> PricingWeight.builder()
                        .demandWeight(0.4)
                        .stockWeight(0.3)
                        .seasonalWeight(0.2)
                        .competitorWeight(0.05)
                        .loyaltyWeight(0.05)
                        .active(true)
                        .build());

        if (request.getDemandWeight() != null) weights.setDemandWeight(request.getDemandWeight());
        if (request.getStockWeight() != null) weights.setStockWeight(request.getStockWeight());
        if (request.getSeasonalWeight() != null) weights.setSeasonalWeight(request.getSeasonalWeight());
        if (request.getCompetitorWeight() != null) weights.setCompetitorWeight(request.getCompetitorWeight());
        if (request.getLoyaltyWeight() != null) weights.setLoyaltyWeight(request.getLoyaltyWeight());

        pricingWeightRepository.save(weights);
    }

    private BigDecimal computeBoundedDynamicPrice(Product product, double seasonalityFactor) {
        ProductStatistic stats = productStatisticRepository.findById(product.getId()).orElse(null);
        PricingWeight weights = pricingWeightRepository.findByActiveTrue().orElse(null);

        DynamicPricingStrategy.PricingContext context =
                new DynamicPricingStrategy.PricingContext(stats, weights, seasonalityFactor);

        BigDecimal rawTarget = pricingStrategy.computeTargetPrice(product, context);
        BigDecimal floor = resolveFloor(product);
        BigDecimal ceiling = resolveCeiling(product);

        // Enforce daily change cap relative to earliest price in the last 24 hours
        LocalDateTime dayAgo = LocalDateTime.now().minusHours(24);
        List<PriceHistory> recent = priceHistoryRepository
                .findByProductIdAndCreatedAtAfterOrderByCreatedAtAsc(product.getId(), dayAgo);
        BigDecimal referencePrice = recent.isEmpty() ? product.getCurrentPrice() : recent.get(0).getOldPrice();

        BigDecimal maxDelta = pricingProperties.getMaxDailyChangePercent();
        BigDecimal dailyMin = referencePrice.multiply(BigDecimal.ONE.subtract(maxDelta)).setScale(2, RoundingMode.HALF_UP);
        BigDecimal dailyMax = referencePrice.multiply(BigDecimal.ONE.add(maxDelta)).setScale(2, RoundingMode.HALF_UP);

        BigDecimal effectiveMin = floor.max(dailyMin);
        BigDecimal effectiveMax = ceiling.min(dailyMax);
        if (effectiveMin.compareTo(effectiveMax) > 0) {
            effectiveMin = floor;
            effectiveMax = ceiling;
        }

        if (rawTarget.compareTo(effectiveMin) < 0) {
            return effectiveMin;
        }
        if (rawTarget.compareTo(effectiveMax) > 0) {
            return effectiveMax;
        }
        return rawTarget;
    }

    private BigDecimal resolveFloor(Product product) {
        BigDecimal configuredFloor = product.getMinPrice() != null
                ? product.getMinPrice()
                : product.getBasePrice().multiply(pricingProperties.getMinFloorMultiplier()).setScale(2, RoundingMode.HALF_UP);
        return configuredFloor.max(pricingProperties.getAbsoluteMinPrice());
    }

    private BigDecimal resolveCeiling(Product product) {
        BigDecimal ceiling = product.getMaxPrice() != null
                ? product.getMaxPrice()
                : product.getBasePrice().multiply(pricingProperties.getMaxCeilingMultiplier()).setScale(2, RoundingMode.HALF_UP);
        BigDecimal floor = resolveFloor(product);
        return ceiling.max(floor);
    }

    private PriceHistoryResponse persistPriceChange(
            Product product,
            BigDecimal oldPrice,
            BigDecimal newPrice,
            String reason,
            String changedBy,
            String strategyName) {

        LocalDateTime now = LocalDateTime.now();

        if (oldPrice.compareTo(newPrice) != 0) {
            product.setCurrentPrice(newPrice);
            productRepository.save(product);
            if (redisCacheService != null) {
                redisCacheService.delete("product:detail:" + product.getId());
                redisCacheService.deleteByPrefix("recommendations:trending:");
            }
        }

        PriceHistory history = priceHistoryRepository.save(PriceHistory.builder()
                .product(product)
                .oldPrice(oldPrice)
                .newPrice(newPrice)
                .reason(reason)
                .changedBy(changedBy)
                .strategyName(strategyName)
                .createdAt(now)
                .build());

        if (oldPrice.compareTo(newPrice) != 0) {
            String eventId = "PRICE_CHANGED:" + product.getId() + ":" + history.getId() + ":" + UUID.randomUUID();
            PriceChangedEvent event = PriceChangedEvent.builder()
                    .eventId(eventId)
                    .productId(product.getId())
                    .productName(product.getName())
                    .oldPrice(oldPrice)
                    .newPrice(newPrice)
                    .reason(reason)
                    .changedBy(changedBy)
                    .changedAt(now)
                    .build();

            outboxService.enqueue(
                    "PRODUCT",
                    String.valueOf(product.getId()),
                    "PRICE_CHANGED",
                    PRICE_EVENTS_TOPIC,
                    String.valueOf(product.getId()),
                    eventId,
                    event
            );
        }

        return mapToResponse(history);
    }

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public BatchPricingResponse applyDynamicPricingBatch(int limit, double seasonalityFactor, boolean optimized) {
        long t0 = System.nanoTime();
        int target = Math.max(1, limit);
        int chunkSize = 500;
        long lastId = 0L;
        int processed = 0;
        int priceChanged = 0;
        long sqlWrites = 0;

        TransactionTemplate txTemplate = new TransactionTemplate(transactionManager);
        txTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        if (!optimized) {
            while (processed < target) {
                int toFetch = Math.min(chunkSize, target - processed);
                List<Long> ids = jdbcTemplate.queryForList(
                        "SELECT id FROM products WHERE active = true AND id > ? ORDER BY id ASC LIMIT ?",
                        Long.class, lastId, toFetch);
                if (ids.isEmpty()) break;
                for (Long id : ids) {
                    lastId = id;
                    PriceHistoryResponse res = txTemplate.execute(s ->
                            applyDynamicPricing(id, "Batch dynamic pricing (naive)", seasonalityFactor));
                    processed++;
                    sqlWrites++; // price_history insert
                    if (res != null && res.getOldPrice().compareTo(res.getNewPrice()) != 0) {
                        priceChanged++;
                        sqlWrites += 2; // products update + outbox_events insert
                    }
                }
            }
        } else {
            String strategyName = pricingStrategy.getStrategyName();
            String reason = "Batch dynamic pricing (" + strategyName + ")";
            while (processed < target) {
                int toFetch = Math.min(chunkSize, target - processed);
                final long cursor = lastId;
                List<Long> ids = jdbcTemplate.queryForList(
                        "SELECT id FROM products WHERE active = true AND id > ? ORDER BY id ASC LIMIT ?",
                        Long.class, cursor, toFetch);
                if (ids.isEmpty()) break;
                lastId = ids.get(ids.size() - 1);

                int[] chunkCounts = txTemplate.execute(status ->
                        processOptimizedChunk(ids, seasonalityFactor, reason, strategyName));
                if (chunkCounts != null) {
                    processed += chunkCounts[0];
                    priceChanged += chunkCounts[1];
                    sqlWrites += chunkCounts[2];
                }
            }
            if (priceChanged > 0 && redisCacheService != null) {
                redisCacheService.deleteByPrefix("recommendations:trending:");
            }
        }

        long durationMs = Math.max(1L, (System.nanoTime() - t0) / 1_000_000L);
        double pps = processed / (durationMs / 1000.0);
        return BatchPricingResponse.builder()
                .mode(optimized ? "optimized" : "naive")
                .requested(target)
                .processed(processed)
                .priceChanged(priceChanged)
                .durationMs(durationMs)
                .productsPerSec(Math.round(pps * 100.0) / 100.0)
                .sqlWrites(sqlWrites)
                .build();
    }

    private int[] processOptimizedChunk(
            List<Long> ids,
            double seasonalityFactor,
            String reason,
            String strategyName) {

        List<Product> products = productRepository.findAllById(ids);
        if (products.isEmpty()) {
            return new int[]{0, 0, 0};
        }

        PricingWeight weights = pricingWeightRepository.findByActiveTrue().orElse(null);
        Map<Long, ProductStatistic> statsMap = new HashMap<>();
        for (ProductStatistic st : productStatisticRepository.findAllById(ids)) {
            statsMap.put(st.getProductId(), st);
        }

        LocalDateTime dayAgo = LocalDateTime.now().minusHours(24);
        Map<Long, BigDecimal> earliest24hOldPrice = new HashMap<>();
        for (PriceHistory ph : priceHistoryRepository.findByProductIdInAndCreatedAtAfterOrderByCreatedAtAsc(ids, dayAgo)) {
            earliest24hOldPrice.putIfAbsent(ph.getProduct().getId(), ph.getOldPrice());
        }

        LocalDateTime now = LocalDateTime.now();
        Timestamp nowTs = Timestamp.valueOf(now);
        BigDecimal maxDelta = pricingProperties.getMaxDailyChangePercent();

        List<Object[]> productUpdates = new ArrayList<>();
        List<Object[]> historyInserts = new ArrayList<>(products.size());
        List<Object[]> outboxInserts = new ArrayList<>();
        List<String> keysToEvict = new ArrayList<>();

        for (Product p : products) {
            BigDecimal oldPrice = p.getCurrentPrice();
            DynamicPricingStrategy.PricingContext ctx =
                    new DynamicPricingStrategy.PricingContext(statsMap.get(p.getId()), weights, seasonalityFactor);
            BigDecimal rawTarget = pricingStrategy.computeTargetPrice(p, ctx);

            BigDecimal floor = resolveFloor(p);
            BigDecimal ceiling = resolveCeiling(p);
            BigDecimal refPrice = earliest24hOldPrice.getOrDefault(p.getId(), oldPrice);
            BigDecimal dailyMin = refPrice.multiply(BigDecimal.ONE.subtract(maxDelta)).setScale(2, RoundingMode.HALF_UP);
            BigDecimal dailyMax = refPrice.multiply(BigDecimal.ONE.add(maxDelta)).setScale(2, RoundingMode.HALF_UP);
            BigDecimal effMin = floor.max(dailyMin);
            BigDecimal effMax = ceiling.min(dailyMax);
            if (effMin.compareTo(effMax) > 0) {
                effMin = floor;
                effMax = ceiling;
            }
            BigDecimal newPrice = rawTarget.compareTo(effMin) < 0 ? effMin
                    : (rawTarget.compareTo(effMax) > 0 ? effMax : rawTarget);

            historyInserts.add(new Object[]{
                    p.getId(), oldPrice, newPrice, reason, "SYSTEM", strategyName, nowTs
            });

            if (oldPrice.compareTo(newPrice) != 0) {
                productUpdates.add(new Object[]{newPrice, p.getId()});
                keysToEvict.add("product:detail:" + p.getId());

                String eventId = "PRICE_CHANGED:" + p.getId() + ":" + UUID.randomUUID();
                PriceChangedEvent evt = PriceChangedEvent.builder()
                        .eventId(eventId)
                        .productId(p.getId())
                        .productName(p.getName())
                        .oldPrice(oldPrice)
                        .newPrice(newPrice)
                        .reason(reason)
                        .changedBy("SYSTEM")
                        .changedAt(now)
                        .build();
                try {
                    String payload = objectMapper.writeValueAsString(evt);
                    outboxInserts.add(new Object[]{
                            eventId, "PRODUCT", String.valueOf(p.getId()), "PRICE_CHANGED",
                            PRICE_EVENTS_TOPIC, String.valueOf(p.getId()), payload,
                            "PENDING", 0, nowTs, nowTs
                    });
                } catch (Exception ignored) {
                }
            }
        }

        int batchSqlStatements = 0;
        if (!productUpdates.isEmpty()) {
            jdbcTemplate.batchUpdate(
                    "UPDATE products SET current_price = ?, version = version + 1 WHERE id = ?",
                    productUpdates);
            batchSqlStatements++;
        }
        if (!historyInserts.isEmpty()) {
            jdbcTemplate.batchUpdate(
                    "INSERT INTO price_history (product_id, old_price, new_price, reason, changed_by, strategy_name, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
                    historyInserts);
            batchSqlStatements++;
        }
        if (!outboxInserts.isEmpty()) {
            jdbcTemplate.batchUpdate(
                    "INSERT INTO outbox_events (event_id, aggregate_type, aggregate_id, event_type, topic, partition_key, payload, status, retry_count, next_retry_at, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    outboxInserts);
            batchSqlStatements++;
        }
        if (!keysToEvict.isEmpty() && redisCacheService != null) {
            redisCacheService.deleteAll(keysToEvict);
        }

        return new int[]{products.size(), productUpdates.size(), batchSqlStatements};
    }

    private PriceHistoryResponse mapToResponse(PriceHistory history) {
        return PriceHistoryResponse.builder()
                .id(history.getId())
                .productId(history.getProduct().getId())
                .oldPrice(history.getOldPrice())
                .newPrice(history.getNewPrice())
                .reason(history.getReason())
                .changedBy(history.getChangedBy())
                .strategyName(history.getStrategyName())
                .createdAt(history.getCreatedAt())
                .build();
    }
}
