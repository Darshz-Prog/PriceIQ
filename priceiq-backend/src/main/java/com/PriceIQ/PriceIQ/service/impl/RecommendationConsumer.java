package com.PriceIQ.PriceIQ.service.impl;

import com.PriceIQ.PriceIQ.dto.request.EventRequest;
import com.PriceIQ.PriceIQ.entity.*;
import com.PriceIQ.PriceIQ.repository.*;
import com.PriceIQ.PriceIQ.service.ScoringStrategy;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Consumer group: recommendation-service
 *
 * Responsibility:
 *   1. Batch-aggregate and UPSERT user_product_features for all events in the Kafka batch.
 *   2. Debounce/deduplicate recommendation recomputation to once per affected user per batch,
 *      and batch-insert top-N recommendations into user_recommendations.
 *
 * Uses Spring Kafka batch listener with AckMode.BATCH and @Transactional so offsets are
 * committed only after the entire batch persists successfully.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RecommendationConsumer {

    private static final String GROUP_ID = "recommendation-service";
    private static final int    TOP_N    = 20;
    private static final int    JDBC_BATCH_SIZE = 200;

    private static final String UPSERT_FEATURE_SQL = """
            INSERT INTO user_product_features
                (user_id, product_id, view_count, cart_count, purchase_count, wishlist_count, last_interaction)
            VALUES (?, ?, GREATEST(0, ?), GREATEST(0, ?), GREATEST(0, ?), GREATEST(0, ?), ?)
            ON CONFLICT (user_id, product_id) DO UPDATE SET
                view_count       = GREATEST(0, user_product_features.view_count + EXCLUDED.view_count),
                cart_count       = GREATEST(0, user_product_features.cart_count + EXCLUDED.cart_count),
                purchase_count   = GREATEST(0, user_product_features.purchase_count + EXCLUDED.purchase_count),
                wishlist_count   = GREATEST(0, user_product_features.wishlist_count + EXCLUDED.wishlist_count),
                last_interaction = GREATEST(user_product_features.last_interaction, EXCLUDED.last_interaction)
            """;

    private static final String INSERT_REC_SQL = """
            INSERT INTO user_recommendations (user_id, product_id, score, rank, generated_at)
            VALUES (?, ?, ?, ?, ?)
            """;

    private final UserProductFeatureRepository featureRepository;
    private final UserRecommendationRepository recommendationRepository;
    private final ScoringStrategy              scoringStrategy;
    private final EventDeduplicationService    deduplicationService;
    private final ObjectMapper                 objectMapper;
    private final JdbcTemplate                 jdbcTemplate;

    @KafkaListener(
            topics = "user-events",
            groupId = GROUP_ID,
            containerFactory = "batchKafkaListenerContainerFactory"
    )
    @Transactional
    public void consumeBatch(List<String> messages) {
        if (messages == null || messages.isEmpty()) {
            return;
        }

        Map<UserProductFeatureId, FeatureDelta> deltas = new LinkedHashMap<>();
        Set<Long> affectedUserIds = new LinkedHashSet<>();

        for (String message : messages) {
            try {
                EventRequest event = objectMapper.readValue(message, EventRequest.class);
                if (event.getUserId() == null || event.getProductId() == null || event.getEventType() == null) {
                    continue;
                }

                if (event.getIdempotencyKey() != null && !event.getIdempotencyKey().isBlank()
                        && !deduplicationService.markIfFirstTime(GROUP_ID, event.getIdempotencyKey())) {
                    log.debug("[recommendation-service] Skipping duplicate idempotencyKey={}", event.getIdempotencyKey());
                    continue;
                }

                UserProductFeatureId key = new UserProductFeatureId(event.getUserId(), event.getProductId());
                FeatureDelta delta = deltas.computeIfAbsent(key, k -> new FeatureDelta());
                applyEventDelta(delta, event);
                affectedUserIds.add(event.getUserId());
            } catch (Exception e) {
                log.error("[recommendation-service] Failed to parse message: {} — {}", message, e.getMessage());
            }
        }

        if (deltas.isEmpty()) {
            return;
        }

        batchUpsertFeatures(deltas);
        regenerateRecommendationsForUsers(affectedUserIds);

        log.debug("[recommendation-service] Processed batch of {} messages ({} unique features, {} users)",
                messages.size(), deltas.size(), affectedUserIds.size());
    }

    private void applyEventDelta(FeatureDelta delta, EventRequest event) {
        switch (event.getEventType()) {
            case PRODUCT_VIEW, PRODUCT_CLICK -> delta.viewDelta++;
            case ADD_TO_CART                 -> delta.cartDelta++;
            case REMOVE_FROM_CART            -> delta.cartDelta--;
            case PURCHASE                    -> delta.purchaseDelta++;
            case ADD_TO_WISHLIST             -> delta.wishlistDelta++;
            case REMOVE_FROM_WISHLIST        -> delta.wishlistDelta--;
            default -> { /* SEARCH, LOGIN, REVIEW — no feature delta */ }
        }
        LocalDateTime ts = event.getTimestamp() != null ? event.getTimestamp() : LocalDateTime.now();
        if (delta.lastInteraction == null || ts.isAfter(delta.lastInteraction)) {
            delta.lastInteraction = ts;
        }
    }

    private void batchUpsertFeatures(Map<UserProductFeatureId, FeatureDelta> deltas) {
        List<Map.Entry<UserProductFeatureId, FeatureDelta>> entries = new ArrayList<>(deltas.entrySet());
        jdbcTemplate.batchUpdate(
                UPSERT_FEATURE_SQL,
                entries,
                JDBC_BATCH_SIZE,
                (ps, entry) -> {
                    UserProductFeatureId id = entry.getKey();
                    FeatureDelta d = entry.getValue();
                    ps.setLong(1, id.getUserId());
                    ps.setLong(2, id.getProductId());
                    ps.setInt(3, d.viewDelta);
                    ps.setInt(4, d.cartDelta);
                    ps.setInt(5, d.purchaseDelta);
                    ps.setInt(6, d.wishlistDelta);
                    ps.setTimestamp(7, Timestamp.valueOf(d.lastInteraction));
                }
        );
    }

    private void regenerateRecommendationsForUsers(Set<Long> userIds) {
        if (userIds.isEmpty()) {
            return;
        }

        List<UserProductFeature> allFeatures = featureRepository.findByUserIdIn(userIds);
        if (allFeatures.isEmpty()) {
            return;
        }

        Map<Long, List<UserProductFeature>> byUser = new HashMap<>();
        for (UserProductFeature f : allFeatures) {
            byUser.computeIfAbsent(f.getId().getUserId(), k -> new ArrayList<>()).add(f);
        }

        List<RecRow> rowsToInsert = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now();

        for (Long userId : userIds) {
            List<UserProductFeature> userFeatures = byUser.get(userId);
            if (userFeatures == null || userFeatures.isEmpty()) {
                continue;
            }

            List<UserProductFeature> topFeatures = userFeatures.stream()
                    .sorted(Comparator.comparingDouble(scoringStrategy::score).reversed()
                            .thenComparing(f -> f.getProduct().getId()))
                    .limit(TOP_N)
                    .toList();

            int rank = 1;
            for (UserProductFeature f : topFeatures) {
                rowsToInsert.add(new RecRow(
                        userId,
                        f.getProduct().getId(),
                        scoringStrategy.score(f),
                        rank++,
                        now
                ));
            }
        }

        recommendationRepository.deleteByUserIdIn(userIds);

        if (!rowsToInsert.isEmpty()) {
            jdbcTemplate.batchUpdate(
                    INSERT_REC_SQL,
                    rowsToInsert,
                    JDBC_BATCH_SIZE,
                    (ps, row) -> {
                        ps.setLong(1, row.userId);
                        ps.setLong(2, row.productId);
                        ps.setDouble(3, row.score);
                        ps.setInt(4, row.rank);
                        ps.setTimestamp(5, Timestamp.valueOf(row.generatedAt));
                    }
            );
        }
    }

    private static final class FeatureDelta {
        int viewDelta;
        int cartDelta;
        int purchaseDelta;
        int wishlistDelta;
        LocalDateTime lastInteraction;
    }

    private record RecRow(Long userId, Long productId, double score, int rank, LocalDateTime generatedAt) {}
}
