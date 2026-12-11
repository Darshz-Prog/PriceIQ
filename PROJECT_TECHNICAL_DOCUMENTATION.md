# PriceIQ — Technical Architecture & Engineering Documentation

**Repository:** `/home/darsh/Java/Project/PriceIQ`  
**Base Git Commit:** `711f6abbaa3fcc8a93179f9499f38fb82fb4adf9` (`711f6ab`) + uncommitted local working-tree changes (hardening, Flyway `V2`–`V6`, performance fixes, benchmarks, and documentation)  
**Verification Date:** 2026-12-11  
**Stack:** Java 21 (`21.0.13.1`), Spring Boot `3.4.4`, PostgreSQL `16` (`postgres:16-alpine`), Redis `7` (`redis:7-alpine`), Apache Kafka `3.8.0` (KRaft), Flyway, Testcontainers `1.21.4`, `jjwt` `0.12.5`, Micrometer/Prometheus/Grafana, React + Vite (Frontend)

---

## 1. High-Level Architecture & Directory Structure

PriceIQ is a modular monolith backend (`priceiq-backend`) paired with a React/Vite SPA (`priceiq-frontend`), backed by PostgreSQL, Redis, and Apache Kafka. (See **Appendix A** for architecture and sequence diagrams.)

```
PriceIQ/
├── .github/workflows/ci.yml        # GitHub Actions CI (JDK 21, mvn -B test)
├── docker-compose.yml              # Postgres 16, Redis 7, Kafka 3.8, Backend, Frontend, Prometheus, Grafana
├── benchmarks/                     # k6 baseline & after summaries (step0-baseline.md, step0-k6-summary.json, after-k6-summary.json)
├── monitoring/                     # Prometheus scrape config & Grafana dashboard provisioning
├── scripts/                        # k6 load scripts (baseline.js) & SQL seeders (seed.sh, seed_volume.sql)
├── priceiq-frontend/               # React + Vite + Tailwind SPA (nginx in Docker)
└── priceiq-backend/
    ├── pom.xml                     # Spring Boot 3.4.4, Java 21, Testcontainers 1.21.4, Flyway, jjwt 0.12.5
    └── src/
        ├── main/java/com/PriceIQ/PriceIQ/
        │   ├── config/             # SecurityConfig, JwtFilter, JwtService, AuthRateLimitFilter, KafkaConfig, RedisConfig, ObservabilityMetrics
        │   ├── controller/         # REST controllers (/api/v1/*, /api/images)
        │   ├── dto/                # Request/Response/Event DTOs
        │   ├── entity/             # JPA entities (User, RefreshToken, Product, Order, OutboxEvent, PriceHistory, etc.)
        │   ├── exception/          # GlobalExceptionHandler & domain exceptions
        │   ├── repository/         # Spring Data JPA repositories
        │   ├── security/           # CustomUserDetailsService, JwtAuthenticationEntryPoint
        │   ├── service/            # Service interfaces + impl/
        │   ├── specification/      # ProductSpecification (JPA Criteria)
        │   └── util/               # UserContextHelper
        ├── main/resources/
        │   ├── application.yaml
        │   └── db/migration/       # Flyway V1..V5 SQL migrations
        └── test/java/com/PriceIQ/PriceIQ/
            ├── controller/         # MockMvc controller tests
            ├── integration/        # Testcontainers (Postgres + Kafka + Redis) integration & chaos tests
            ├── recommendation/     # OfflineRecommendationEvaluatorTest
            ├── security/           # SecurityAndEventsIntegrationTest, AuthSecurityHardeningTest
            └── service/            # Unit & micro-benchmark tests
```

---

## 2. Verification Status Summary

| Area | Status | Evidence / Notes |
| :--- | :--- | :--- |
| **Oversell protection & concurrent inventory deduction** | **Verified** | `OversellAndIdempotencyIntegrationTest` (2/2 passed after fixing `newFixedThreadPool(32)` deadlock -> `newFixedThreadPool(threadCount)` in test harness). Atomic conditional `UPDATE` + `CHECK (stock_quantity >= 0)`. |
| **Transactional outbox, retries, deduplication & chaos recovery** | **Verified** | `OutboxChaosIntegrationTest` (2/2 passed): 1,000 operations during paused Kafka container drained with 0 lost events and 0 double-counted stats. |
| **Database constraints & invalid-write rejection** | **Verified** | `DatabaseInvariantsIntegrationTest` (1/1 passed): enforces `stock_quantity >= 0`, price floor, `uk_reviews_user_product`, `uk_orders_user_idempotency_key`, and `idx_products_active_in_stock`. |
| **Dynamic pricing, price history & limits** | **Verified** | `DynamicPricingIntegrationTest` (1/1 passed) & `DynamicPricingStrategyTest` (2/2 passed): `[min_price, max_price]` bounds, `price_history` audit, idempotent price-drop alerts. |
| **Event idempotency & statistics consistency** | **Verified** | `OutboxChaosIntegrationTest` + `OversellAndIdempotencyIntegrationTest` + `SecurityAndEventsIntegrationTest` (passed). |
| **Auth & security hardening (rotation, secret validation, rate limiting, 400 JSON)** | **Fixed & Verified** | `AuthSecurityHardeningTest` (6/6 passed) & `SecurityAndEventsIntegrationTest` (6/6 passed). |
| **Systemic latency regression & outbox retention** | **Fixed & Verified** | Controlled A/B/C k6 benchmarks (`76.29 req/s`, `151.42ms` overall p95, `0.00%` checkout error) + `OutboxRetentionJob` + `V6` indexes. |
| **Redis caching p95 & throughput** | **Benchmark Tagged** | `RedisCacheBenchmarkIntegrationTest` tagged `@Tag("benchmark")` (excluded from default `mvn test` due to container p95 jitter; isolated run `24.830ms -> 12.338ms` p95). |
| **`order-events` consumer & DLT bean** | **Unresolved (Known Gap)** | No `@KafkaListener` for `order-events` and no `order-events-dlt` `NewTopic` bean in `KafkaConfig`. |

---

## 3. Test Reconciliation & Execution Results

### 3.1 Resolving Previous Discrepancies
1. **38 Reported vs. 39 Listed Tests:**
   - The original codebase had **40 `@Test` methods across 18 test classes**.
   - The previous table omitted `PriceIqApplicationTests` (1 test) and listed the 7 `@Test` methods in the 5 Testcontainers classes (`1 + 1 + 2 + 2 + 1 = 7`), totaling `32 + 7 = 39`.
   - When Docker was unavailable, the 5 Testcontainers classes failed in `AbstractPostgresKafkaIntegrationTest.<clinit>`, causing Maven Surefire to report **1 class-level error per class (5 errors)** instead of 7 individual test methods: `33 non-Testcontainers tests + 5 class errors = 38`.
2. **`SecurityAndEventsIntegrationTest` Docker Discrepancy:**
   - `SecurityAndEventsIntegrationTest` does **not** extend `AbstractPostgresKafkaIntegrationTest`. It uses `@SpringBootTest` with `src/test/resources/application.yaml` (`jdbc:postgresql://localhost:5432/PriceIQ`) and `@MockitoBean KafkaProducerService`, so it ran against local PostgreSQL without Docker.
   - The same applies to `PriceIqApplicationTests`, `ProductSearchBenchmarkTest`, `RecommendationConsumerBenchmarkTest`, and the newly added `AuthSecurityHardeningTest`. (Note: in CI without a local PostgreSQL service on port 5432, those 5 classes require a PostgreSQL instance.)
3. **Mapping the 5 Previously Errored Suites:**
   - `DatabaseInvariantsIntegrationTest` (1 test)
   - `DynamicPricingIntegrationTest` (1 test)
   - `OutboxChaosIntegrationTest` (2 tests)
   - `OversellAndIdempotencyIntegrationTest` (2 tests)
   - `RedisCacheBenchmarkIntegrationTest` (1 test)

### 3.2 Complete Test Suite Inventory & Observed Execution (`2026-12-11`)
With `AuthSecurityHardeningTest` (6 tests) added, Testcontainers upgraded to `1.21.4`, and `RedisCacheBenchmarkIntegrationTest` tagged `@Tag("benchmark")` (excluded from default `mvn test` via `maven-surefire-plugin`):
- **Total:** **46 `@Test` methods across 19 test classes** (**45** deterministic tests in default `mvn -B test` + **1** `@Tag("benchmark")` test).
- **Default Suite Command:** `cd priceiq-backend && DOCKER_HOST=unix:///home/darsh/.docker/desktop/docker.sock mvn -B test`
- **Observed Result:** **`Tests run: 45, Failures: 0, Errors: 0, Skipped: 0`** (Duration: `02:12 min`).
- **On-Demand Benchmark Test:** `mvn -B test -Dgroups=benchmark -DexcludedGroups="" -Dtest=RedisCacheBenchmarkIntegrationTest` (isolated run passed: `DB_ONLY p95=24.830ms, 142.4 req/s` vs `REDIS_CACHE p95=12.338ms, 226.6 req/s`).

| Category | Test Class | Tests | Status (Full Run) | Target / Dependencies |
| :--- | :--- | ---: | :--- | :--- |
| **Context** | `PriceIqApplicationTests` | 1 | Passed | Local Postgres (`5432`) |
| **Unit** | `CartServiceTest` | 5 | Passed | Mockito |
| **Unit** | `DynamicPricingStrategyTest` | 2 | Passed | Pure unit |
| **Unit** | `ProductServiceTest` | 3 | Passed | Mockito |
| **Unit** | `RecommendationServiceTest` | 5 | Passed | Mockito |
| **Unit** | `RedisCacheServiceTest` | 2 | Passed | Mockito |
| **Unit** | `WeightedScoringStrategyTest` | 1 | Passed | Pure unit |
| **Controller** | `ProductControllerTest` | 1 | Passed | MockMvc |
| **Controller** | `RecommendationControllerTest` | 4 | Passed | MockMvc |
| **Evaluation** | `OfflineRecommendationEvaluatorTest` | 1 | Passed | Pure unit |
| **Security** | `SecurityAndEventsIntegrationTest` | 6 | Passed | Local Postgres (`5432`) + `@MockitoBean KafkaProducerService` |
| **Security** | `AuthSecurityHardeningTest` | 6 | Passed | Local Postgres (`5432`) + `@MockitoBean KafkaProducerService` |
| **Benchmark** | `ProductSearchBenchmarkTest` | 1 | Passed | Local Postgres (`5432`) |
| **Benchmark** | `RecommendationConsumerBenchmarkTest` | 1 | Passed | Local Postgres (`5432`) + `@MockitoBean KafkaProducerService` |
| **Database (IT)** | `DatabaseInvariantsIntegrationTest` | 1 | Passed | Testcontainers (Postgres + Kafka) |
| **Pricing (IT)** | `DynamicPricingIntegrationTest` | 1 | Passed | Testcontainers (Postgres + Kafka) |
| **Chaos (IT)** | `OutboxChaosIntegrationTest` | 2 | Passed | Testcontainers (Postgres + Kafka) |
| **Concurrency (IT)** | `OversellAndIdempotencyIntegrationTest` | 2 | Passed | Testcontainers (Postgres + Kafka) |
| **Cache (Benchmark)** | `RedisCacheBenchmarkIntegrationTest` | 1 | `@Tag("benchmark")` (Passed isolated) | Testcontainers (Postgres + Kafka + Redis) |

---

## 4. Performance Evidence (Before vs. After)

### 4.1 PostgreSQL FTS + Trigram Search (`100,000+` Products)
1. **Local Seeded DB (`localhost:5432/PriceIQ`, `100,000` products, `COUNT(*)` for `'Samsung'`):**
   - **Before (`benchmarks/step0-baseline.md`, unindexed `UPPER(name) LIKE '%Samsung%'`):** `Seq Scan on products`, `5,549` buffer hits, `97,777` rows filtered out, **`102.685 ms`** execution time.
   - **After (`V4__product_search_fts_and_trgm.sql`, `search_vector @@ websearch_to_tsquery('english', 'Samsung') OR name ILIKE '%Samsung%'`):** `Bitmap Heap Scan` combining `Bitmap Index Scan` on `idx_products_search_vector` and `idx_products_name_trgm`, `2,251` buffer accesses (`1909 hit + 342 read`), **`17.590 ms`** execution time (**5.84x faster**).
2. **`ProductSearchBenchmarkTest` (`100,000` synthetic rows inside Test/local Postgres, `LIMIT 10` for `'iphone'`):**
   - **Before (`UPPER(name) LIKE UPPER('%iphone%')`):** `60.880 ms` (`Index Scan` filtering `104,990` rows, `964 hit + 4,740 read`).
   - **After (FTS + trigram GIN):** `2.399 ms` (`BitmapOr` + top-N heapsort, `799 hit + 1 read`) — **25.38x faster**.

### 4.2 Controlled A/B/C k6 Load Benchmark (`scripts/k6/baseline.js`, 25 VUs, 30s Steady State)
- **Methodology:** Identical machine state (`priceiq-postgres`, `priceiq-redis`, `priceiq-k6-kafka`), `100,000` products, `1,000,000+` `user_events`, `java -Xms512m -Xmx1024m`. Each configuration ran 1 discarded 15s warmup followed by 3 measured 30s runs (`VUS=25`); median values are reported.
- **Root-Cause Findings (from `/actuator/prometheus` & `pg_stat_activity`):**
  1. **HikariCP Pool Starvation (Dominant Bottleneck):** With default `maximum-pool-size=10`, HTTP handlers + `OutboxPublisher` (200 sequential Kafka `.get()` calls inside `@Transactional`) + 3 Kafka consumers saturated all 10 connections (`active=10/10`, `idle=0`, `pending=7.0`, `hikaricp_connections_acquire_seconds_sum=149.16s` in `current_all_on` and `396.75s` in `iso_no_ratelimit`, vs `46.59s` when `app.outbox.enabled=false`).
  2. **`open-in-view=true` & Per-Request User Lookup:** `pg_stat_activity` showed up to `4` connections `idle in transaction` during load, and `JwtFilter` executed `SELECT * FROM users WHERE email = ?` on every HTTP request.
  3. **Missing `browse` Index:** `EXPLAIN (ANALYZE, BUFFERS)` on `SELECT * FROM products WHERE category = 'Electronics' ORDER BY current_price ASC LIMIT 20 OFFSET 400` showed a `Seq Scan on products` filtering `93,333` rows (`15.37ms` isolated).
- **Fixes Applied:**
  - `spring.jpa.open-in-view=false` + `@Transactional(readOnly = true)` on `ProductServiceImpl` read methods; Hikari sized to `maximum-pool-size=15`, `minimum-idle=5`.
  - Non-critical `PRODUCT_VIEW` / `SEARCH` telemetry moved to `@Async("eventTrackingExecutor")` (2–4 threads, bounded queue `2000`), preserving synchronous transactional outbox for orders, payments, and pricing.
  - `OutboxPublisher` pipelines Kafka `send()` futures in parallel before `.get()` + `saveAll(batch)`.
  - `CustomUserDetailsService` caches `UserDetails` for 30s (`app.security.user-cache-ttl-seconds=30`).
  - `V6__browse_and_outbox_indexes.sql` adds `idx_products_category_price`, `idx_products_brand`, `idx_outbox_events_published_at`, and `idx_processed_events_processed_at`.

| Configuration | Throughput | Overall p95 | Browse p95 | Search p95 | Feed p95 | Checkout p95 | Checkout Err |
| :--- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| **Baseline (`711f6ab`)** | `72.85 req/s` | `97.13 ms` | `106.03 ms` | `105.38 ms` | `56.63 ms` | `7.00 ms` | `100.00%`* |
| **Pre-fix (`current_all_on`)** | `70.61 req/s` | `197.66 ms` | `219.74 ms` | `214.61 ms` | `138.83 ms` | `154.75 ms` | `1.83%` |
| **Toggle: `app.outbox.enabled=false`** | `78.20 req/s` | `123.90 ms` | `135.72 ms` | `128.37 ms` | `101.04 ms` | `74.35 ms` | `0.00%` |
| **Toggle: `app.cache.enabled=false`** | `73.54 req/s` | `170.54 ms` | `190.45 ms` | `196.37 ms` | `98.67 ms` | `102.55 ms` | `0.00%` |
| **Toggle: `app.kafka.consumers-enabled=false`** | `59.05 req/s` | `326.83 ms` | `356.96 ms` | `394.03 ms` | `200.81 ms` | `222.90 ms` | `0.00%` |
| **Toggle: `auth-rate-limit.enabled=false`** | `55.73 req/s` | `327.42 ms` | `356.78 ms` | `390.55 ms` | `207.57 ms` | `258.30 ms` | `0.00%` |
| **Fixed (`fixed_all_on`, V6 + Hikari 15 + Async)** | **`76.29 req/s`** | **`151.42 ms`** | **`164.37 ms`** | **`173.90 ms`** | **`98.23 ms`** | **`77.00 ms`** | **`0.00%`** |

*\*`711f6ab` failed checkout because the updated `baseline.js` omits `userId` (which `711f6ab` required). In `fixed_all_on`, `hikaricp_connections_acquire_seconds_sum` dropped from `149.16s` (`current_all_on`) to `23.25s` with `0.0` pending connections.*

### 4.3 Redis Cache, Kafka Batching & Recommendation Quality
| Benchmark | Before | After | Source / Conditions |
| :--- | :--- | :--- | :--- |
| **Redis Cache (`product:detail` + `trending`)** | `24.830 ms` p95, `142.4 req/s` | `12.338 ms` p95, `226.6 req/s` | `RedisCacheBenchmarkIntegrationTest` (isolated run, 200 iterations, Testcontainers Postgres+Redis; full-suite run saw jitter `14.454ms -> 20.695ms`) |
| **DB Writes per 1,000 Kafka Events** | `9,750` SQL writes (`1,000` recomputations) | `14` SQL writes (`99.86%` reduction), `100` recomputations (`90.00%` reduction), `12` JDBC batches | `RecommendationConsumerBenchmarkTest` (50 users × 10 products × 20 events, 2 batches of 500) |
| **Recommendation `Precision@5` / `@10`** | Trending baseline: `P@5=0.0052`, `P@10=0.0073` | WeightedDefault: `P@5=0.0249`, `P@10=0.0275`; WeightedTuned: `P@5=0.0258`, `P@10=0.0258` | `OfflineRecommendationEvaluatorTest` (500 users, 200 products, 15,971 events, 24d train / 6d holdout, 233 eval users) |

### 4.4 Dynamic Pricing Operational Impact Under Concurrent Load
- **Method:** Controlled k6 (`25 VUs`, 1 discarded `15s` warmup + 3 measured `30s` runs, reporting median and `min..max`). Concurrent `POST /api/v1/prices/recalculate-batch?limit=N` triggered at `t=10s` during each run (`N = 1k, 10k, 100k`).
- **Naive vs. Optimized Batching:** Naive per-product `applyDynamicPricing()` executed `~9` SQL operations + `KEYS` Redis prefix scan per product (`111.79–121.20 products/s`, taking `89.45s` for `10k` products). Chunked JDBC batching (`500`-product chunks in `PricingAlgorithmServiceImpl.applyDynamicPricingBatch`, batched `products`/`price_history`/`outbox_events` writes + `deleteAll` key eviction + single trending invalidation) achieved **`2,016–3,953 products/s`** (`~28x` faster for `10k`, `582` SQL batch statements vs `~290k` individual writes for `~97k` products).
- **Read Latency Impact:** Under `1k` and `10k` optimized batches, k6 `overall` and `browse` p95 stayed within baseline noise (`131.37ms` and `144.95ms` vs `127.67ms` no-pricing). At `100k` (`96,970` active products, `92,620`–`96,970` repriced), `overall` p95 rose by `+32.4ms` (`160.08ms`), `browse` p95 rose `+35.7ms` (`176.89ms`), throughput dipped `-2.2%` (`74.63` vs `76.34 req/s`), `outbox_events` peaked at `81,537 PENDING` rows and took `60.07s` post-run to drain (`notification-service` processed `57,910` median events during the window). Raw outputs: `benchmarks/part1-pricing-operational-impact-opt.json`.

| Scenario (3 runs, 25 VUs) | Throughput (med) | Overall p95 | Browse p95 (min..max) | Search p95 | Feed p95 | Batch Duration / Rate | SQL Writes | Peak Outbox Pending |
| :--- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| **A: No pricing** | `76.34 req/s` | `127.67 ms` | `141.23 ms` (`136.81..158.19`) | `132.20 ms` | `105.96 ms` | — | `0` | `30` |
| **B-naive: 1k** | `76.65 req/s` | `129.08 ms` | `140.36 ms` (`135.74..145.16`) | `122.71 ms` | `102.29 ms` | `8,251 ms` (`121.2/s`) | `2,900` | `104` |
| **B-naive: 10k** | `79.22 req/s` | `110.73 ms` | `120.43 ms` (`111.50..121.65`) | `124.63 ms` | `78.02 ms` | `89,452 ms` (`111.8/s`) | `29,102` | `117` |
| **B-opt: 1k** | `74.16 req/s` | `144.95 ms` | `153.50 ms` (`151.94..157.71`) | `145.91 ms` | `120.15 ms` | `253–496 ms` (`2,016–3,953/s`) | `6` | `26` (`244` max) |
| **B-opt: 10k** | `76.02 req/s` | `131.37 ms` | `140.80 ms` (`133.44..147.58`) | `143.47 ms` | `108.18 ms` | `2,681–3,157 ms` (`3,168–3,730/s`) | `60` | `7,692` |
| **B-opt: 100k** (`96,970` active) | `74.63 req/s` | `160.08 ms` | `176.89 ms` (`135.59..185.69`) | `146.09 ms` | `109.74 ms` | `28,544–33,228 ms` (`2,918–3,397/s`) | `582` | `81,500` (`60.1s` drain) |

### 4.5 Dynamic Pricing Business-Value Simulation (**Simulated**)
- **Simulator (`PricingSimulationEvaluatorTest`):** Deterministic, seeded (`30` seeds × `90` days × `1,000` products = `2.7M` product-days per regime), comparing **STATIC** pricing against the real `DemandBasedPricingStrategy` class. Raw output: `benchmarks/part2-pricing-simulation.json`.
- **Stated Assumptions:** `units_sold ~ Poisson(base_demand * (price/ref_price)^(-elasticity) * seasonality)`, capped by stock; `seasonality(day) = 1 + 0.20*sin(2π*day/30)`; `COGS = 0.65 * ref_price` (35% static gross margin); fixed restock policy (reorder `50` units when `stock <= 15`, `3`-day lead time); bounds `[0.70*ref_price, 1.30*ref_price]`, max daily change `±15%`.
- **Invariants Verified:** `bound_violations == 0` across all `10.8M` simulated product-days; `100%` of price changes recorded a `PriceHistory` entry.
- **Honest Findings:** In elastic regimes (`1.5`, `2.0`), `DemandBasedPricingStrategy` increased revenue (`+0.77%`, `+1.44%`), units sold (`+1.96%`, `+2.62%`), and reduced stockout days (`-7.1%`, `-10.4%`). However, because it is a rule-based heuristic that discounts overstocked/moderate-demand items rather than a margin-optimizing elasticity solver, **gross margin declined `-0.76%` to `-2.56%`** across all regimes, and in the **inelastic regime (`0.5`)** discounting reduced both revenue (`-0.46%`) and margin (`-2.56%`).

| Elasticity Mean (Range) | Static Revenue (95% CI) | Dynamic Revenue (95% CI) | Rev Δ | Static Margin | Dynamic Margin | Margin Δ | Stockout Days (S → D) | Sell-Through (S → D) | Daily Volatility |
| :--- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| **0.5** (`0.35..0.65`) | `101.66M` (`100.92..102.39M`) | `101.19M` (`100.44..101.93M`) | **`-0.46%`** | `35.58M` | `34.67M` | **`-2.56%`** | `630.6 → 609.6` | `93.22% → 93.24%` | `1.18%` |
| **1.0** (`0.70..1.30`) | `101.59M` (`100.75..102.43M`) | `101.77M` (`100.94..102.60M`) | **`+0.18%`** | `35.56M` | `34.87M` | **`-1.94%`** | `642.7 → 607.2` | `93.25% → 93.35%` | `1.19%` |
| **1.5** (`1.05..1.95`) | `102.50M` (`101.60..103.41M`) | `103.29M` (`102.38..104.21M`) | **`+0.77%`** | `35.88M` | `35.38M` | **`-1.37%`** | `636.1 → 590.6` | `93.25% → 93.46%` | `1.19%` |
| **2.0** (`1.40..2.60`) | `101.15M` (`100.34..101.95M`) | `102.60M` (`101.80..103.40M`) | **`+1.44%`** | `35.40M` | `35.13M` | **`-0.76%`** | `642.1 → 575.3` | `93.22% → 93.50%` | `1.20%` |

---

## 5. Security Findings & Implemented Fixes

1. **Refresh-Token Rotation, Reuse Detection & Revocation (Fixed):**
   - Added `V5__refresh_tokens.sql` (`refresh_tokens` table storing SHA-256 `token_hash`, `user_id`, `expires_at`, `revoked`, `replaced_by_hash`).
   - `AuthServiceImpl.refreshToken()` validates JWT signature, expiration, and `token_type=refresh`, verifies the token hash in PostgreSQL, rotates to a new refresh token, and **revokes all active refresh tokens for the user** if reuse of an already-revoked token is detected.
   - Added `POST /api/v1/auth/logout` (`AuthController`, `AuthServiceImpl.logout`) to revoke refresh tokens.
2. **JWT Secret Management & Token-Type Enforcement (Fixed):**
   - Removed the hardcoded fallback JWT secret from `src/main/resources/application.yaml` (`jwt.secret: ${JWT_SECRET:}`). `JwtService.validateSecret()` (`@PostConstruct`) fails startup if `JWT_SECRET` is missing or `< 32` bytes.
   - Added `token_type` (`access` / `refresh`) and `jti` claims in `JwtService`; `JwtFilter` rejects refresh tokens on API endpoints and catches `JwtException` instead of throwing 500.
   - Removed `System.out.println` token/header logging from `JwtFilter`.
   - Fixed `JwtAuthenticationEntryPoint` `LocalDateTime` Jackson serialization (`LocalDateTime.now().toString()`).
3. **Authentication Endpoint Rate Limiting (Fixed):**
   - Added `AuthRateLimitFilter` (`OncePerRequestFilter`) in `SecurityConfig` rate-limiting `POST /api/v1/auth/login`, `/register`, and `/refresh-token` per client IP (`app.security.auth-rate-limit.max-requests=30`, `window-seconds=60`), returning `429 Too Many Requests` with `Retry-After`.
4. **Remaining Observations:**
   - `/actuator/**` remains `permitAll()` in `SecurityConfig` (for Prometheus scraping `/actuator/prometheus` and Docker healthchecks).
   - `AdminController` remains commented out.

---

## 6. Outbox, Kafka & Event-Flow Guarantees and Limitations

1. **Transaction Boundary (`processed_events` + Business Writes):**
   - All four consumers (`ActivityConsumer`, `AnalyticsConsumer`, `PriceChangeConsumer`, `RecommendationConsumer`) annotate their listener methods with `@Transactional`. `EventDeduplicationService.markIfFirstTime(...)` (`JdbcTemplate` `INSERT ... ON CONFLICT DO NOTHING`) executes inside the same Spring-managed PostgreSQL transaction as the business writes.
   - *Caveat:* `RecommendationConsumer.consumeBatch()` only calls `markIfFirstTime` when `event.getIdempotencyKey()` is non-blank; events without `idempotencyKey` are not deduplicated there (unlike the other three consumers, which fall back to `X-Event-Id` or SHA-256 of the payload).
2. **Outbox Ordering with `FOR UPDATE SKIP LOCKED`:**
   - `OutboxPublisher` polls `outbox_events` (`ORDER BY id ASC LIMIT 200 FOR UPDATE SKIP LOCKED`). If multiple publisher instances run concurrently, instance B skips rows locked by instance A and publishes later IDs concurrently. **Strict global or per-key ordering is not guaranteed across multiple publisher instances.**
3. **Retention & Cleanup:**
   - `OutboxRetentionJob` (`@Scheduled(cron = "${app.outbox.cleanup-cron:0 0 3 * * *}")`) deletes `PUBLISHED` `outbox_events` and `processed_events` older than `app.outbox.retention-days` (default `7`) in batches of `1,000` rows, backed by `idx_outbox_events_published_at` and `idx_processed_events_processed_at` (`V6`).
4. **Topics, Consumers, Retries & DLT:**
   - `KafkaConfig` defines `user-events`, `user-events-dlt`, `price-events`, `price-events-dlt`, and `order-events` (default 2 partitions, 1 replica).
   - **Retry/DLT:** Uses `DefaultErrorHandler` with in-memory `FixedBackOff(200L, 2L)` (2 retries, 200ms apart) before `DeadLetterPublishingRecoverer` routes to `<topic>-dlt`. There are **no separate retry topics**.
   - **`order-events` Gap:** `OrderServiceImpl` enqueues `ORDER_CREATED` / `ORDER_CANCELLED` to `order-events`, but there is **no `@KafkaListener` consumer** for `order-events` and **no `order-events-dlt` `NewTopic` bean** in `KafkaConfig`.
5. **Single-Broker Availability:**
   - `docker-compose.yml` runs a single Apache Kafka `3.8.0` KRaft broker (`KAFKA_OFFSETS_TOPIC_REPLICATION_FACTOR: 1`) and `KafkaConfig` defaults `app.kafka.topic-replicas=1`. There is **no broker-level HA**; a broker outage pauses event delivery while PostgreSQL buffers `PENDING` outbox rows.

---

## 7. Reproducible Execution Instructions

### 7.1 Prerequisites & Environment
- Java 21, Maven `3.8.7+`, Docker (`29.x` / Docker Desktop), `psql`, `k6 v0.55.0`.
- For Docker Desktop on Linux where `/var/run/docker.sock` is root-owned, export `DOCKER_HOST=unix://$HOME/.docker/desktop/docker.sock`.

### 7.2 Run Complete Test Suite
```bash
cd priceiq-backend
DOCKER_HOST=unix://$HOME/.docker/desktop/docker.sock mvn -B test
```

### 7.3 Docker Compose Startup
```bash
export JWT_SECRET="replace-with-at-least-32-byte-secret-key"
docker compose up -d --build
```

### 7.4 Database Migration & 100k/1M Seeding
Flyway (`V1`–`V5`) runs automatically on backend startup. To seed `100,000` products, `1,000,000` `user_events`, and `10,000` orders into local PostgreSQL (`localhost:5432/PriceIQ`):
```bash
./scripts/seed/seed.sh
```

### 7.5 k6 Load Benchmark
```bash
k6 run -e BASE_URL=http://localhost:8081 -e VUS=25 -e DURATION=2m \
  --summary-export=benchmarks/after-k6-summary.json \
  scripts/k6/baseline.js
```

---

## Appendix A: Architecture & Outbox Diagrams

```mermaid
flowchart LR
    Client[React SPA / API Client] --> Nginx[Frontend / Nginx]
    Nginx --> API[Spring Boot 3.4.4 Backend :8081]
    API --> PG[(PostgreSQL 16)]
    API --> Redis[(Redis 7 Cache)]
    API -->|Transactional Outbox| PG
    Outbox[OutboxPublisher @Scheduled] -->|FOR UPDATE SKIP LOCKED| PG
    Outbox -->|Publish| Kafka[(Apache Kafka 3.8.0)]
    Kafka --> Consumers[Activity / Analytics / Recommendation / PriceChange Consumers]
    Consumers --> PG
    Consumers -->|Failures after 2 retries| DLT[(Kafka *-dlt Topics)]
    Prometheus[Prometheus :9090] -->|Scrape /actuator/prometheus| API
    Grafana[Grafana :3000] --> Prometheus
```

```mermaid
sequenceDiagram
    participant S as Service (Order/Event/Pricing)
    participant DB as PostgreSQL
    participant P as OutboxPublisher
    participant K as Kafka Broker
    participant C as Kafka Consumer

    S->>DB: BEGIN TX: Save entity + OutboxEvent (PENDING)
    DB-->>S: COMMIT
    P->>DB: SELECT ... FOR UPDATE SKIP LOCKED (PENDING)
    P->>K: Send message (topic, partitionKey, payload)
    alt Publish succeeds
        P->>DB: Update OutboxEvent -> PUBLISHED
    else Publish fails
        P->>DB: Increment retry_count, set next_retry_at (or FAILED)
    end
    K->>C: Deliver message
    C->>DB: BEGIN TX: INSERT processed_events ON CONFLICT DO NOTHING
    alt Already processed
        C-->>K: Ack (skip)
    else New event
        C->>DB: Apply business logic + COMMIT
    end
```
