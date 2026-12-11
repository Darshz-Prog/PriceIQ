package com.PriceIQ.PriceIQ.recommendation;

import com.PriceIQ.PriceIQ.entity.EventType;
import com.PriceIQ.PriceIQ.entity.ProductStatistic;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Reproducible offline recommendation evaluation pipeline.
 *
 * Splits user events temporally (first 24 days = train, last 6 days = holdout)
 * to prevent data leakage, holds out future PURCHASE events, and compares
 * Trending-Only Baseline vs WeightedScoringStrategy (default & tuned weights)
 * on Precision@5 and Precision@10.
 */
class OfflineRecommendationEvaluatorTest {

    record SimEvent(long userId, long productId, EventType type, LocalDateTime timestamp) {}

    record FeatureAgg(int views, int carts, int purchases, int wishlists, LocalDateTime lastInteraction) {
        FeatureAgg add(EventType type, LocalDateTime ts) {
            LocalDateTime latest = (lastInteraction == null || ts.isAfter(lastInteraction)) ? ts : lastInteraction;
            return switch (type) {
                case PRODUCT_VIEW, PRODUCT_CLICK -> new FeatureAgg(views + 1, carts, purchases, wishlists, latest);
                case ADD_TO_CART -> new FeatureAgg(views, carts + 1, purchases, wishlists, latest);
                case PURCHASE -> new FeatureAgg(views, carts, purchases + 1, wishlists, latest);
                case ADD_TO_WISHLIST -> new FeatureAgg(views, carts, purchases, wishlists + 1, latest);
                default -> this;
            };
        }
    }

    @Test
    void evaluateWeightedRecommendationsAgainstTrendingBaseline() {
        final int numUsers = 500;
        final int numProducts = 200;
        final int numCategories = 10;
        final LocalDateTime start = LocalDateTime.of(2026, 11, 1, 0, 0);
        final LocalDateTime splitCutoff = start.plusDays(24);
        final LocalDateTime end = start.plusDays(30);

        Random rng = new Random(42L);
        List<SimEvent> allEvents = new ArrayList<>();

        // Assign each user 2 preferred categories and generate 30 days of realistic funnel events
        for (int u = 1; u <= numUsers; u++) {
            int favCat1 = rng.nextInt(numCategories);
            int favCat2 = (favCat1 + 1 + rng.nextInt(numCategories - 1)) % numCategories;

            int interactions = 20 + rng.nextInt(25);
            for (int i = 0; i < interactions; i++) {
                boolean inPreferred = rng.nextDouble() < 0.80;
                int cat = inPreferred ? (rng.nextBoolean() ? favCat1 : favCat2) : rng.nextInt(numCategories);
                long productId = cat * (numProducts / numCategories) + rng.nextInt(numProducts / numCategories) + 1L;

                long minutesOffset = (long) (rng.nextDouble() * Duration.between(start, end).toMinutes());
                LocalDateTime ts = start.plusMinutes(minutesOffset);

                double p = rng.nextDouble();
                EventType type;
                if (p < 0.55) {
                    type = EventType.PRODUCT_VIEW;
                } else if (p < 0.75) {
                    type = EventType.ADD_TO_WISHLIST;
                } else if (p < 0.90) {
                    type = EventType.ADD_TO_CART;
                } else {
                    type = EventType.PURCHASE;
                }
                allEvents.add(new SimEvent(u, productId, type, ts));
            }
        }

        // Temporal split: train < splitCutoff, holdout >= splitCutoff
        List<SimEvent> trainEvents = allEvents.stream()
                .filter(e -> e.timestamp().isBefore(splitCutoff))
                .toList();
        List<SimEvent> holdoutPurchases = allEvents.stream()
                .filter(e -> !e.timestamp().isBefore(splitCutoff) && e.type() == EventType.PURCHASE)
                .toList();

        // Build training-only user_product_features & product_statistics
        Map<Long, Map<Long, FeatureAgg>> userTrainFeatures = new HashMap<>();
        Map<Long, ProductStatistic> trainStats = new HashMap<>();

        for (SimEvent e : trainEvents) {
            userTrainFeatures
                    .computeIfAbsent(e.userId(), k -> new HashMap<>())
                    .merge(e.productId(), new FeatureAgg(0, 0, 0, 0, null).add(e.type(), e.timestamp()),
                            (a, b) -> new FeatureAgg(
                                    a.views() + b.views(),
                                    a.carts() + b.carts(),
                                    a.purchases() + b.purchases(),
                                    a.wishlists() + b.wishlists(),
                                    a.lastInteraction().isAfter(b.lastInteraction()) ? a.lastInteraction() : b.lastInteraction()
                            ));

            ProductStatistic stat = trainStats.computeIfAbsent(e.productId(), id ->
                    ProductStatistic.builder().productId(id).viewCount(0L).cartCount(0L).purchaseCount(0L).build());
            switch (e.type()) {
                case PRODUCT_VIEW, PRODUCT_CLICK -> stat.setViewCount(stat.getViewCount() + 1);
                case ADD_TO_CART -> stat.setCartCount(stat.getCartCount() + 1);
                case PURCHASE -> stat.setPurchaseCount(stat.getPurchaseCount() + 1);
                default -> {}
            }
        }

        // Build holdout purchase ground truth per user
        Map<Long, Set<Long>> holdoutByUser = new HashMap<>();
        for (SimEvent e : holdoutPurchases) {
            holdoutByUser.computeIfAbsent(e.userId(), k -> new HashSet<>()).add(e.productId());
        }

        // Trending-only baseline ranking from training stats
        List<Long> trendingRanking = trainStats.values().stream()
                .sorted(Comparator
                        .comparingDouble((ProductStatistic s) ->
                                s.getViewCount() * 1.0 + s.getCartCount() * 3.0 + s.getPurchaseCount() * 10.0)
                        .reversed()
                        .thenComparingLong(ProductStatistic::getProductId))
                .map(ProductStatistic::getProductId)
                .toList();

        double maxTrend = trainStats.values().stream()
                .mapToDouble(s -> s.getViewCount() * 1.0 + s.getCartCount() * 3.0 + s.getPurchaseCount() * 10.0)
                .max().orElse(1.0);

        // Evaluate users who have both training history and >=1 holdout purchase
        List<Long> evalUsers = holdoutByUser.keySet().stream()
                .filter(userTrainFeatures::containsKey)
                .sorted()
                .toList();

        double baseP5 = 0, baseP10 = 0;
        double defaultP5 = 0, defaultP10 = 0;
        double tunedP5 = 0, tunedP10 = 0;

        for (Long userId : evalUsers) {
            Set<Long> truth = holdoutByUser.get(userId);
            Map<Long, FeatureAgg> features = userTrainFeatures.get(userId);

            // 1. Trending-only baseline
            List<Long> baselineTop10 = trendingRanking.stream().limit(10).toList();
            baseP5 += precisionAtK(baselineTop10, truth, 5);
            baseP10 += precisionAtK(baselineTop10, truth, 10);

            // 2. Existing WeightedScoringStrategy (VIEW=1, WISHLIST=2, CART=3, PURCHASE=10, POP=0.5)
            List<Long> defaultTop10 = rankWithWeights(
                    features, trainStats, maxTrend, splitCutoff, trendingRanking,
                    1.0, 2.0, 3.0, 10.0, 0.5);
            defaultP5 += precisionAtK(defaultTop10, truth, 5);
            defaultP10 += precisionAtK(defaultTop10, truth, 10);

            // 3. Tuned Weights (higher cart/wishlist intent & lower purchase-repeat bias: VIEW=1, WISHLIST=3, CART=5, PURCHASE=8, POP=1.0)
            List<Long> tunedTop10 = rankWithWeights(
                    features, trainStats, maxTrend, splitCutoff, trendingRanking,
                    1.0, 3.0, 5.0, 8.0, 1.0);
            tunedP5 += precisionAtK(tunedTop10, truth, 5);
            tunedP10 += precisionAtK(tunedTop10, truth, 10);
        }

        int n = evalUsers.size();
        baseP5 /= n; baseP10 /= n;
        defaultP5 /= n; defaultP10 /= n;
        tunedP5 /= n; tunedP10 /= n;

        System.out.printf(
                "OFFLINE_EVAL_RESULT totalEvents=%d trainEvents=%d holdoutPurchases=%d evalUsers=%d | " +
                "Trending P@5=%.4f P@10=%.4f | WeightedDefault P@5=%.4f P@10=%.4f | WeightedTuned P@5=%.4f P@10=%.4f%n",
                allEvents.size(), trainEvents.size(), holdoutPurchases.size(), n,
                baseP5, baseP10, defaultP5, defaultP10, tunedP5, tunedP10);

        assertTrue(n > 100, "Must evaluate a meaningful number of users");
        assertTrue(defaultP5 > baseP5, "WeightedScoringStrategy P@5 must outperform trending-only baseline");
        assertTrue(defaultP10 > baseP10, "WeightedScoringStrategy P@10 must outperform trending-only baseline");
    }

    private static List<Long> rankWithWeights(
            Map<Long, FeatureAgg> features,
            Map<Long, ProductStatistic> trainStats,
            double maxTrend,
            LocalDateTime refTime,
            List<Long> trendingFallback,
            double wView, double wWishlist, double wCart, double wPurchase, double wPop) {

        List<Long> ranked = new ArrayList<>(features.entrySet().stream()
                .map(e -> {
                    long pid = e.getKey();
                    FeatureAgg f = e.getValue();
                    double base = f.views() * wView + f.wishlists() * wWishlist + f.carts() * wCart + f.purchases() * wPurchase;
                    long daysSince = Duration.between(f.lastInteraction(), refTime).toDays();
                    double recency = daysSince == 0 ? 5.0 : (daysSince <= 7 ? 3.0 : (daysSince <= 30 ? 1.0 : 0.0));
                    ProductStatistic s = trainStats.get(pid);
                    double pop = s == null ? 0.0
                            : (s.getViewCount() * 1.0 + s.getCartCount() * 3.0 + s.getPurchaseCount() * 10.0) / Math.max(1.0, maxTrend);
                    return Map.entry(pid, base + recency + pop * wPop);
                })
                .sorted(Map.Entry.<Long, Double>comparingByValue(Comparator.reverseOrder())
                        .thenComparingLong(Map.Entry::getKey))
                .limit(10)
                .map(Map.Entry::getKey)
                .toList());

        for (Long pid : trendingFallback) {
            if (ranked.size() >= 10) break;
            if (!ranked.contains(pid)) {
                ranked.add(pid);
            }
        }
        return ranked;
    }

    private static double precisionAtK(List<Long> recommended, Set<Long> truth, int k) {
        if (recommended.isEmpty()) return 0.0;
        int limit = Math.min(k, recommended.size());
        int hits = 0;
        for (int i = 0; i < limit; i++) {
            if (truth.contains(recommended.get(i))) {
                hits++;
            }
        }
        return (double) hits / k;
    }
}
