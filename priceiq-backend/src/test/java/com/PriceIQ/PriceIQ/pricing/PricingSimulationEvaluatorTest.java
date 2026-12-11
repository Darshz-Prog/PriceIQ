package com.PriceIQ.PriceIQ.pricing;

import com.PriceIQ.PriceIQ.entity.PriceHistory;
import com.PriceIQ.PriceIQ.entity.PricingWeight;
import com.PriceIQ.PriceIQ.entity.Product;
import com.PriceIQ.PriceIQ.entity.ProductStatistic;
import com.PriceIQ.PriceIQ.service.DynamicPricingStrategy;
import com.PriceIQ.PriceIQ.service.impl.DemandBasedPricingStrategy;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Deterministic, seeded business-value simulator comparing STATIC pricing
 * against the real DemandBasedPricingStrategy over 90 days x 30 seeds x 1,000 products.
 *
 * Tagged "benchmark" so it runs on demand without slowing default CI unit tests.
 */
@Tag("benchmark")
public class PricingSimulationEvaluatorTest {

    private static final int DAYS = 90;
    private static final int NUM_SEEDS = 30;
    private static final int NUM_PRODUCTS = 1000;
    private static final double COST_RATIO = 0.65; // Assumed COGS = 65% of ref_price (35% static margin)
    private static final double MIN_MULT = 0.70;
    private static final double MAX_MULT = 1.30;
    private static final double MAX_DAILY_DELTA = 0.15;
    private static final int REORDER_POINT = 15;
    private static final int REORDER_QTY = 50;
    private static final int RESTOCK_LEAD_DAYS = 3;

    record SimMetrics(
            double revenue,
            double grossMargin,
            double unitsSold,
            double stockoutDays,
            double sellThrough,
            double priceVolatility,
            int boundViolations,
            int priceChanges,
            int historyRows
    ) {}

    @Test
    void simulateStaticVsDynamicPricingAcrossElasticityRegimes() throws Exception {
        DemandBasedPricingStrategy strategy = new DemandBasedPricingStrategy();
        PricingWeight weights = PricingWeight.builder()
                .demandWeight(0.4)
                .stockWeight(0.3)
                .seasonalWeight(0.3)
                .active(true)
                .build();

        double[] elasticityMeans = {0.5, 1.0, 1.5, 2.0};
        List<Map<String, Object>> regimeResults = new ArrayList<>();

        for (double elasMean : elasticityMeans) {
            List<SimMetrics> staticRuns = new ArrayList<>(NUM_SEEDS);
            List<SimMetrics> dynamicRuns = new ArrayList<>(NUM_SEEDS);

            for (int seed = 1; seed <= NUM_SEEDS; seed++) {
                staticRuns.add(runEpisode(seed, elasMean, false, strategy, weights));
                SimMetrics dyn = runEpisode(seed, elasMean, true, strategy, weights);
                assertEquals(0, dyn.boundViolations(), "Bound violations must be 0");
                assertEquals(dyn.priceChanges(), dyn.historyRows(), "Every price change must have a PriceHistory row");
                dynamicRuns.add(dyn);
            }

            Map<String, Object> regime = new LinkedHashMap<>();
            regime.put("elasticityMean", elasMean);
            regime.put("elasticityRange", List.of(round2(elasMean * 0.7), round2(elasMean * 1.3)));
            regime.put("static", summarize(staticRuns));
            regime.put("dynamic", summarize(dynamicRuns));
            regime.put("deltaPct", computeDeltas(staticRuns, dynamicRuns));
            regimeResults.add(regime);

            Map<String, Object> sSum = summarize(staticRuns);
            Map<String, Object> dSum = summarize(dynamicRuns);
            Map<String, Double> dlt = computeDeltas(staticRuns, dynamicRuns);
            System.out.printf(Locale.US,
                    "SIM_REGIME elas=%.1f | StaticRev=%.0f DynRev=%.0f (%.2f%%) | StaticMargin=%.0f DynMargin=%.0f (%.2f%%) | " +
                    "StaticUnits=%.0f DynUnits=%.0f (%.2f%%) | StockoutDays S=%.0f D=%.0f | Volatility D=%.4f%n",
                    elasMean,
                    ((Map<?, ?>) sSum.get("revenue")).get("mean"),
                    ((Map<?, ?>) dSum.get("revenue")).get("mean"),
                    dlt.get("revenuePct"),
                    ((Map<?, ?>) sSum.get("grossMargin")).get("mean"),
                    ((Map<?, ?>) dSum.get("grossMargin")).get("mean"),
                    dlt.get("grossMarginPct"),
                    ((Map<?, ?>) sSum.get("unitsSold")).get("mean"),
                    ((Map<?, ?>) dSum.get("unitsSold")).get("mean"),
                    dlt.get("unitsSoldPct"),
                    ((Map<?, ?>) sSum.get("stockoutDays")).get("mean"),
                    ((Map<?, ?>) dSum.get("stockoutDays")).get("mean"),
                    ((Map<?, ?>) dSum.get("priceVolatility")).get("mean"));
        }

        Map<String, Object> output = new LinkedHashMap<>();
        output.put("assumptions", Map.of(
                "days", DAYS,
                "seeds", NUM_SEEDS,
                "productsPerSeed", NUM_PRODUCTS,
                "cogsRatio", COST_RATIO,
                "demandModel", "Poisson(baseDemand * (price / refPrice)^(-elasticity) * seasonality), capped by stock",
                "restockPolicy", "Reorder " + REORDER_QTY + " units when stock <= " + REORDER_POINT + " (lead time " + RESTOCK_LEAD_DAYS + " days)",
                "bounds", "[" + MIN_MULT + "*refPrice, " + MAX_MULT + "*refPrice], maxDailyDelta=" + MAX_DAILY_DELTA
        ));
        output.put("regimes", regimeResults);

        File outFile = new File("../benchmarks/part2-pricing-simulation.json");
        if (!outFile.getParentFile().exists()) {
            outFile = new File("benchmarks/part2-pricing-simulation.json");
        }
        outFile.getParentFile().mkdirs();
        ObjectMapper mapper = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
        mapper.writeValue(outFile, output);
    }

    private SimMetrics runEpisode(
            long seed,
            double elasMean,
            boolean dynamic,
            DemandBasedPricingStrategy strategy,
            PricingWeight weights) {

        Random rng = new Random(seed * 10007L + Math.round(elasMean * 100));

        double[] refPrice = new double[NUM_PRODUCTS];
        double[] cost = new double[NUM_PRODUCTS];
        double[] elasticity = new double[NUM_PRODUCTS];
        double[] baseDemand = new double[NUM_PRODUCTS];
        int[] stock = new int[NUM_PRODUCTS];
        int[] pendingRestockDay = new int[NUM_PRODUCTS];
        Arrays.fill(pendingRestockDay, -1);

        Product[] products = new Product[NUM_PRODUCTS];
        ProductStatistic[] stats = new ProductStatistic[NUM_PRODUCTS];

        long totalStockAvailable = 0;
        for (int p = 0; p < NUM_PRODUCTS; p++) {
            refPrice[p] = 20.0 + rng.nextDouble() * 480.0;
            cost[p] = refPrice[p] * COST_RATIO;
            elasticity[p] = elasMean * (0.7 + rng.nextDouble() * 0.6);
            baseDemand[p] = 1.0 + rng.nextDouble() * 7.0;
            stock[p] = 15 + rng.nextInt(136);
            totalStockAvailable += stock[p];

            BigDecimal bp = BigDecimal.valueOf(refPrice[p]).setScale(2, RoundingMode.HALF_UP);
            products[p] = Product.builder()
                    .id((long) (p + 1))
                    .basePrice(bp)
                    .currentPrice(bp)
                    .minPrice(bp.multiply(BigDecimal.valueOf(MIN_MULT)).setScale(2, RoundingMode.HALF_UP))
                    .maxPrice(bp.multiply(BigDecimal.valueOf(MAX_MULT)).setScale(2, RoundingMode.HALF_UP))
                    .stockQuantity(stock[p])
                    .active(true)
                    .build();

            stats[p] = ProductStatistic.builder()
                    .productId((long) (p + 1))
                    .viewCount(0L)
                    .cartCount(0L)
                    .purchaseCount(0L)
                    .build();
        }

        double totalRevenue = 0.0;
        double totalMargin = 0.0;
        long totalUnitsSold = 0;
        long stockoutDays = 0;
        double volatilitySum = 0.0;
        long volatilityCount = 0;
        int boundViolations = 0;
        int priceChanges = 0;
        List<PriceHistory> histories = new ArrayList<>();

        for (int day = 0; day < DAYS; day++) {
            double seasonality = 1.0 + 0.20 * Math.sin(2.0 * Math.PI * day / 30.0);

            for (int p = 0; p < NUM_PRODUCTS; p++) {
                // Receive restock if due
                if (pendingRestockDay[p] == day) {
                    stock[p] += REORDER_QTY;
                    totalStockAvailable += REORDER_QTY;
                    pendingRestockDay[p] = -1;
                }
                products[p].setStockQuantity(stock[p]);

                BigDecimal oldPrice = products[p].getCurrentPrice();
                BigDecimal newPrice = oldPrice;

                if (dynamic) {
                    DynamicPricingStrategy.PricingContext ctx =
                            new DynamicPricingStrategy.PricingContext(stats[p], weights, seasonality);
                    BigDecimal raw = strategy.computeTargetPrice(products[p], ctx);
                    BigDecimal floor = products[p].getMinPrice();
                    BigDecimal ceiling = products[p].getMaxPrice();
                    BigDecimal dailyMin = oldPrice.multiply(BigDecimal.valueOf(1.0 - MAX_DAILY_DELTA)).setScale(2, RoundingMode.HALF_UP);
                    BigDecimal dailyMax = oldPrice.multiply(BigDecimal.valueOf(1.0 + MAX_DAILY_DELTA)).setScale(2, RoundingMode.HALF_UP);
                    BigDecimal effMin = floor.max(dailyMin);
                    BigDecimal effMax = ceiling.min(dailyMax);
                    if (effMin.compareTo(effMax) > 0) {
                        effMin = floor;
                        effMax = ceiling;
                    }
                    newPrice = raw.compareTo(effMin) < 0 ? effMin : (raw.compareTo(effMax) > 0 ? effMax : raw);

                    if (newPrice.compareTo(floor) < 0 || newPrice.compareTo(ceiling) > 0) {
                        boundViolations++;
                    }
                    if (newPrice.compareTo(oldPrice) != 0) {
                        priceChanges++;
                        products[p].setCurrentPrice(newPrice);
                        histories.add(PriceHistory.builder()
                                .product(products[p])
                                .oldPrice(oldPrice)
                                .newPrice(newPrice)
                                .reason("Sim")
                                .changedBy("SIM")
                                .strategyName(strategy.getStrategyName())
                                .createdAt(LocalDateTime.now())
                                .build());
                    }
                    volatilitySum += Math.abs(newPrice.doubleValue() - oldPrice.doubleValue()) / oldPrice.doubleValue();
                    volatilityCount++;
                }

                double priceVal = newPrice.doubleValue();
                double lambda = baseDemand[p] * Math.pow(priceVal / refPrice[p], -elasticity[p]) * seasonality;
                int demand = samplePoisson(rng, lambda);
                int sold = Math.min(stock[p], demand);

                if (stock[p] == 0) {
                    stockoutDays++;
                }
                stock[p] -= sold;
                totalUnitsSold += sold;
                totalRevenue += sold * priceVal;
                totalMargin += sold * (priceVal - cost[p]);

                // Update rolling/cumulative engagement signals for next day's pricing
                int views = samplePoisson(rng, lambda * 8.0);
                int carts = samplePoisson(rng, lambda * 2.0);
                stats[p].setViewCount((long) views);
                stats[p].setCartCount((long) carts);
                stats[p].setPurchaseCount((long) sold);

                if (stock[p] <= REORDER_POINT && pendingRestockDay[p] == -1) {
                    pendingRestockDay[p] = day + RESTOCK_LEAD_DAYS;
                }
            }
        }

        double sellThrough = totalStockAvailable > 0 ? (double) totalUnitsSold / totalStockAvailable : 0.0;
        double volatility = volatilityCount > 0 ? volatilitySum / volatilityCount : 0.0;
        return new SimMetrics(totalRevenue, totalMargin, totalUnitsSold, stockoutDays, sellThrough,
                volatility, boundViolations, priceChanges, histories.size());
    }

    private int samplePoisson(Random rng, double lambda) {
        if (lambda <= 0.0) return 0;
        if (lambda < 30.0) {
            double l = Math.exp(-lambda);
            int k = 0;
            double p = 1.0;
            do {
                k++;
                p *= rng.nextDouble();
            } while (p > l);
            return k - 1;
        }
        // Normal approximation for large lambda
        double val = Math.round(lambda + Math.sqrt(lambda) * rng.nextGaussian());
        return (int) Math.max(0.0, val);
    }

    private Map<String, Object> summarize(List<SimMetrics> runs) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("revenue", ci(runs.stream().mapToDouble(SimMetrics::revenue).toArray()));
        out.put("grossMargin", ci(runs.stream().mapToDouble(SimMetrics::grossMargin).toArray()));
        out.put("unitsSold", ci(runs.stream().mapToDouble(SimMetrics::unitsSold).toArray()));
        out.put("stockoutDays", ci(runs.stream().mapToDouble(SimMetrics::stockoutDays).toArray()));
        out.put("sellThrough", ci(runs.stream().mapToDouble(SimMetrics::sellThrough).toArray()));
        out.put("priceVolatility", ci(runs.stream().mapToDouble(SimMetrics::priceVolatility).toArray()));
        return out;
    }

    private Map<String, Double> computeDeltas(List<SimMetrics> stat, List<SimMetrics> dyn) {
        double sRev = Arrays.stream(stat.stream().mapToDouble(SimMetrics::revenue).toArray()).average().orElse(0);
        double dRev = Arrays.stream(dyn.stream().mapToDouble(SimMetrics::revenue).toArray()).average().orElse(0);
        double sMar = Arrays.stream(stat.stream().mapToDouble(SimMetrics::grossMargin).toArray()).average().orElse(0);
        double dMar = Arrays.stream(dyn.stream().mapToDouble(SimMetrics::grossMargin).toArray()).average().orElse(0);
        double sUnits = Arrays.stream(stat.stream().mapToDouble(SimMetrics::unitsSold).toArray()).average().orElse(0);
        double dUnits = Arrays.stream(dyn.stream().mapToDouble(SimMetrics::unitsSold).toArray()).average().orElse(0);
        return Map.of(
                "revenuePct", round2((dRev - sRev) * 100.0 / sRev),
                "grossMarginPct", round2((dMar - sMar) * 100.0 / sMar),
                "unitsSoldPct", round2((dUnits - sUnits) * 100.0 / sUnits)
        );
    }

    private Map<String, Double> ci(double[] vals) {
        double mean = Arrays.stream(vals).average().orElse(0.0);
        double var = Arrays.stream(vals).map(v -> (v - mean) * (v - mean)).sum() / Math.max(1, vals.length - 1);
        double halfCi = 1.96 * Math.sqrt(var) / Math.sqrt(vals.length);
        return Map.of(
                "mean", round4(mean),
                "ci95Low", round4(mean - halfCi),
                "ci95High", round4(mean + halfCi)
        );
    }

    private double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private double round4(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }
}
