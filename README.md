# PriceIQ

**Event-driven e-commerce platform with precomputed recommendations, an auditable dynamic-pricing engine, and production-style reliability controls.**

[![CI](https://github.com/Darshz-Prog/PriceIQ/actions/workflows/ci.yml/badge.svg)](https://github.com/Darshz-Prog/PriceIQ/actions/workflows/ci.yml)
[![Java](https://img.shields.io/badge/Java-21-007396?style=flat-square&logo=openjdk&logoColor=white)](https://openjdk.org/projects/jdk/21/)
[![Spring Boot](https://img.shields.io/badge/Spring_Boot-3.4.4-6DB33F?style=flat-square&logo=springboot&logoColor=white)](https://spring.io/projects/spring-boot)
[![Apache Kafka](https://img.shields.io/badge/Apache_Kafka-3.8-231F20?style=flat-square&logo=apachekafka&logoColor=white)](https://kafka.apache.org/)
[![PostgreSQL](https://img.shields.io/badge/PostgreSQL-16-4169E1?style=flat-square&logo=postgresql&logoColor=white)](https://www.postgresql.org/)
[![Redis](https://img.shields.io/badge/Redis-7-DC382D?style=flat-square&logo=redis&logoColor=white)](https://redis.io/)
[![React](https://img.shields.io/badge/React-18-61DAFB?style=flat-square&logo=react&logoColor=black)](https://react.dev/)
[![Docker](https://img.shields.io/badge/Docker-Compose-2496ED?style=flat-square&logo=docker&logoColor=white)](https://docs.docker.com/compose/)

PriceIQ is a full-stack commerce system built to exercise the parts of backend engineering that simple CRUD demos skip: asynchronous telemetry, transactional consistency, cache invalidation, concurrency, failure recovery, and measurable performance. It combines a Spring Boot 3 / Java 21 backend, PostgreSQL 16, Apache Kafka 3.8 in KRaft mode, Redis 7, and a React 18 single-page storefront.

The repository includes seed scripts and verified runs at **100,000 products**, **1.1M+ user events**, **45 tests in the default suite + 2 benchmark suites**, Docker Compose orchestration, Prometheus/Grafana dashboards, and documented before/after measurements.

**Deep dive:** [Technical documentation and methodology](PROJECT_TECHNICAL_DOCUMENTATION.md) · [API contract](docs/api-contract.md) · [Monitoring guide](monitoring/README.md)

---

## At a Glance

| Signal                     | Verified result (2026-12-12)                                                                                                  |
| :------------------------- | :---------------------------------------------------------------------------------------------------------------------------- |
| **Test suite**             | `45/45` tests in the default suite green locally and in GitHub Actions; `47` tests total including 2 tagged benchmark suites  |
| **Search performance**     | `32.29 ms → 2.49 ms` (**12.98×**) on the 100k-row benchmark; `55.61 ms → 8.53 ms` median on the raw SQL `COUNT(*)` comparison |
| **Recommendation writes**  | `9,750 → 14` SQL writes per 1,000 events (**99.86%** reduction)                                                               |
| **Recommendation quality** | `Precision@5` `0.0052 → 0.0249` (≈4.8× over the trending baseline)                                                            |
| **Dynamic pricing**        | Up to `3,953 products/s` in optimized batches (≈28× faster than the naive path for 10k products)                              |
| **Load test**              | `76.29 req/s`, `151.42 ms` overall p95, `0.00%` checkout errors after outbox/pool/index fixes                                 |
| **Data scale**             | `100,000` products, `1,129,911` user events, `10,000` orders                                                                  |

> Benchmarks are environment-sensitive. Absolute latency varies with host load and buffer cache; the repository records the methodology, raw evidence, and repeat runs rather than presenting single-run numbers as universal.

---

## Contents

- [Why This Project](#why-this-project)
- [System Architecture](#system-architecture)
- [Technology Stack](#technology-stack)
- [Core Capabilities](#core-capabilities)
- [Recommendation Engine](#recommendation-engine)
- [Dynamic Pricing](#dynamic-pricing)
- [Reliability and Event Pipeline](#reliability-and-event-pipeline)
- [Data Model and Migrations](#data-model-and-migrations)
- [Security](#security)
- [Observability](#observability)
- [Testing and CI](#testing-and-ci)
- [Measured Results](#measured-results)
- [API Reference](#api-reference)
- [Running Locally](#running-locally)
- [Configuration](#configuration)
- [Project Layout](#project-layout)
- [Roadmap and Known Gaps](#roadmap-and-known-gaps)
- [Engineering Notes](#engineering-notes)
- [Contributing](#contributing)
- [License and Author](#license-and-author)

---

## Why This Project

A commerce platform has two very different workloads:

1. **Synchronous transactions** — browse, search, cart, checkout, payment. These must stay fast and correct under concurrency.
2. **Asynchronous intelligence** — recommendations, analytics, pricing, notifications. These are expensive, tolerate seconds of delay, and must never block a purchase.

PriceIQ keeps those workloads separate:

- Core commerce runs through a conventional layered Spring Boot API with PostgreSQL transactions.
- Behavioral events are written to a **transactional outbox** and published to Kafka by a scheduled publisher, so broker outages cannot break checkout.
- Independent consumer groups maintain user-product affinity, aggregate engagement counters, append the immutable event log, and react to price changes.
- Personalized feeds are **precomputed** into `user_recommendations`; the feed endpoint is an indexed read, not a live aggregation.
- Redis caches hot product details and trending results with jittered TTLs to avoid synchronized expiry.
- Every optimization in this repository is backed by a before/after measurement or a failure-injection test.

The result is a portfolio-scale system that demonstrates the trade-offs behind event-driven design rather than only the happy path.

---

## System Architecture

```mermaid
flowchart LR
    SPA["React 18 SPA<br/>Vite + Tailwind"] --> NGINX["Nginx / Vite dev server"]
    NGINX -->|REST + JWT| API["Spring Boot 3.4.4 API<br/>:8081"]

    subgraph API_LAYER["API Process"]
        SEC["Security filter chain<br/>JWT + rate limiting"]
        SVC["Domain services<br/>catalog, cart, orders, pricing"]
        REC["Recommendation query service"]
        OUTBOX["OutboxPublisher<br/>scheduled"]
        API --> SEC
        SEC --> SVC
        SEC --> REC
    end

    SVC -->|"business rows + outbox row<br/>in one transaction"| PG[("PostgreSQL 16")]
    REC -->|"indexed reads"| PG
    SVC --> REDIS[("Redis 7<br/>product / trending cache")]

    OUTBOX -->|"FOR UPDATE SKIP LOCKED"| PG
    OUTBOX -->|"publish user-events, price-events"| KAFKA[("Kafka 3.8 KRaft<br/>2 partitions / topic")]

    KAFKA --> ACT["ActivityConsumer"]
    KAFKA --> ANA["AnalyticsConsumer"]
    KAFKA --> RCON["RecommendationConsumer"]
    KAFKA --> PCR["PriceChangeConsumer<br/>price-drop alerts"]

    ACT --> PG
    ANA --> PG
    RCON --> PG
    PCR --> PG
    ANA -.->|"invalidate trending cache"| REDIS

    PROM["Prometheus :9090"] -->|"/actuator/prometheus"| API
    GRAF["Grafana :3000"] --> PROM
```

### Synchronous request path

1. The SPA sends a JWT-authenticated request through Nginx (production) or Vite (development).
2. `JwtFilter` validates the token, rejects refresh tokens on API routes, and populates the security context.
3. Domain services execute within transactional boundaries and never perform recommendation computation inline.
4. Product catalog reads may be served from Redis; recommendation feeds read precomputed rows.

### Asynchronous event path

```mermaid
sequenceDiagram
    autonumber
    participant S as Service (order / cart / event / pricing)
    participant DB as PostgreSQL
    participant P as OutboxPublisher
    participant K as Kafka
    participant C as Consumer group
    participant R as Redis

    S->>DB: BEGIN: business write + OutboxEvent(PENDING)
    DB-->>S: COMMIT
    P->>DB: SELECT ... FOR UPDATE SKIP LOCKED (PENDING)
    P->>K: Publish (topic, key, payload)
    alt publish succeeds
        P->>DB: Mark PUBLISHED
    else publish fails
        P->>DB: Increment retry / schedule next attempt
    end
    K->>C: Deliver batch
    C->>DB: INSERT processed_events ON CONFLICT DO NOTHING
    alt already processed
        C-->>K: Acknowledge and skip
    else new event
        C->>DB: Apply idempotent business updates + COMMIT
        C->>R: Invalidate affected cache keys when required
    end
```

### Component responsibilities

- **`JwtFilter`, `AuthRateLimitFilter`** — stateless authentication, token-type enforcement, per-IP auth throttling.
- **Domain services** — catalog, cart, wishlist, orders, payments, reviews, pricing, analytics, image upload.
- **`OutboxPublisher`** — polls pending outbox rows in batches and publishes them with retry accounting.
- **`ActivityConsumer`** — appends raw, immutable telemetry to `user_events`.
- **`AnalyticsConsumer`** — maintains `product_statistics` counters used by trending and pricing.
- **`RecommendationConsumer`** — batch-upserts `user_product_features`, deduplicates recomputation per user per batch, and replaces top-20 `user_recommendations`.
- **`PriceChangeConsumer`** — consumes `price-events`, deduplicates recipients, and sends idempotent price-drop alerts.
- **Prometheus / Grafana** — scrape application and outbox metrics; dashboards are provisioned from `monitoring/`.

---

## Technology Stack

| Layer             | Technology                                                | Why it is used                                                               |
| :---------------- | :-------------------------------------------------------- | :--------------------------------------------------------------------------- |
| **Runtime**       | Java 21 (OpenJDK)                                         | LTS runtime, records, pattern matching, modern concurrency primitives        |
| **Framework**     | Spring Boot 3.4.4, Spring Security 6                      | Dependency injection, transactions, security, actuator                       |
| **Persistence**   | PostgreSQL 16, Spring Data JPA / Hibernate 6              | ACID transactions, constraints, partial indexes, full-text search, `pg_trgm` |
| **Migrations**    | Flyway (`V1`–`V6`)                                        | Versioned schema with `ddl-auto: validate`; no runtime schema drift          |
| **Caching**       | Redis 7                                                   | Product-detail and trending caches with TTL jitter and targeted invalidation |
| **Streaming**     | Apache Kafka 3.8 (KRaft), Spring Kafka                    | Durable event log, independent consumer groups, batch listeners              |
| **Reliability**   | Transactional outbox, `processed_events`, retry + DLT     | At-least-once delivery with idempotent consumers                             |
| **API docs**      | Springdoc OpenAPI 2.8.5                                   | Generated OpenAPI contract and Swagger UI                                    |
| **Frontend**      | React 18.3, React Router 6.28, Vite 6.4, Tailwind 3.4     | Fast SPA development and small production bundles                            |
| **HTTP / icons**  | Axios 1.7, Lucide React                                   | Interceptors for JWT injection, consistent icon set                          |
| **Observability** | Micrometer, Prometheus, Grafana                           | HTTP percentiles, outbox gauges, dashboard provisioning                      |
| **Testing**       | JUnit 5, Mockito, MockMvc, Testcontainers 1.21.4          | Unit, controller, integration, concurrency, chaos tests                      |
| **Delivery**      | Docker multi-stage builds, Docker Compose, GitHub Actions | Reproducible local stack and CI with a real PostgreSQL service               |

---

## Core Capabilities

### Commerce

- **Catalog and discovery** — paginated listing with dynamic JPA Specification filters for category, brand(s), price range, stock status, sorting, and direction.
- **Search** — PostgreSQL full-text search (`tsvector`) combined with trigram similarity, exposed as `/api/v1/products/search`.
- **Product detail** — multi-image gallery, primary-image flag, display order, and key/value attributes.
- **Cart and wishlist** — authenticated per-user cart mutations, quantity updates, item removal, clear-cart, and duplicate-safe wishlist entries.
- **Orders** — multi-item orders with subtotal, tax, shipping, unique order numbers, and idempotency-key protection against duplicate submission.
- **Payments** — payment records for `CARD`, `UPI`, `NET_BANKING`, `WALLET`, and `CASH_ON_DELIVERY` with status tracking. **Gateway integration is simulated**; no external processor is called.
- **Reviews** — one review per user/product (enforced by a unique constraint) with aggregate rating updates.
- **Image upload** — local media storage served by the backend.

### Recommendations

- Precomputed personalized feed with cold-start fallback to trending.
- Content-based similarity using brand, price proximity, and attribute Jaccard overlap.
- Frequently-bought-together analysis from historical order line items, with category fallback.
- Global trending from pre-aggregated engagement counters.
- Offline evaluation harness with time-based train/holdout splits.

### Pricing

- Rule-based demand/stock/seasonality strategy with configurable weights.
- Bounded price changes, manual override, price history, and batch recalculation.
- Optimized JDBC batching for large repricing runs.
- Simulation harness comparing static and dynamic pricing across elasticity regimes.

### Platform

- Transactional outbox with scheduled publisher and dead-letter topics.
- Idempotent consumers backed by a `processed_events` table.
- Oversell protection through atomic conditional updates plus a database `CHECK` constraint.
- Flyway-managed schema, Redis caching, Prometheus metrics, Grafana dashboards.
- CI that provisions PostgreSQL 16 and runs the full default suite.

---

## Recommendation Engine

PriceIQ uses explainable scoring rather than a black-box model. The default strategy is deliberately simple so its behavior can be evaluated, tuned, and replaced.

### Personalized feed

For each `(user, product)` pair, `WeightedScoringStrategy` computes:

```text
score = 1.0 × views
      + 2.0 × wishlists
      + 3.0 × carts
      + 10.0 × purchases
      + recencyBonus
      + 0.5 × normalizedPopularity
```

Recency bonus: `+5.0` for today, `+3.0` within 7 days, `+1.0` within 30 days, otherwise `0`.

Popularity is normalized by the maximum trend score, cached in-process for 60 seconds to avoid repeated table scans. The top 20 products per user are written to `user_recommendations`; the feed endpoint reads them in rank order.

### Similar products

Candidates in the same category are scored by:

```text
similarity = brandBonus
           + 0.30 × max(0, 1 - |sourcePrice - candidatePrice| / sourcePrice)
           + 0.20 × Jaccard(attributeKeys)
```

Brand match adds `0.50`. The source product is excluded, and only active, in-stock products are considered. Ties break deterministically by `productId`.

### Frequently bought together

Co-purchase frequency is derived directly from shared `order_id` values in `order_items`. If fewer co-purchased products exist than the requested limit, the remaining slots are filled with popular products from the same category.

### Offline evaluation

`OfflineRecommendationEvaluatorTest` builds a chronological split (`24` days train / `6` days holdout) from `15,971` events and evaluates ranking quality on `233` eligible users:

| Strategy          | Precision@5 | Precision@10 |
| :---------------- | ----------: | -----------: |
| Trending baseline |    `0.0052` |     `0.0073` |
| WeightedDefault   |    `0.0249` |     `0.0275` |
| WeightedTuned     |    `0.0258` |     `0.0258` |

The weighted strategy improves Precision@5 by roughly **4.8×** over trending. The evaluator also supports tuned weights, but the repository keeps the conservative default in production code.

### Consumer batching

`RecommendationConsumer` uses a batch listener with `AckMode.BATCH`. It:

- aggregates all events in the batch into a single set of feature upserts,
- recomputes recommendations at most once per affected user per batch,
- writes features and recommendations with JDBC batching.

On a 1,000-event workload this reduced SQL writes from `9,750` to `14` and recomputations from `1,000` to `100`.

---

## Dynamic Pricing

`DemandBasedPricingStrategy` combines three signals:

- **Demand** — weighted views, carts, and purchases mapped into `[-1, +1]`.
- **Stock pressure** — low stock raises price; overstock applies a markdown.
- **Seasonality** — a caller-supplied factor around `1.0`.

The composite signal is clamped to a **±20%** adjustment around the product base price, then constrained by `[min_price, max_price]` and a maximum 24-hour change of **15%**. Every change writes a `price_history` row with the old price, new price, strategy, and reason.

### Batch repricing

The naive implementation applies one product at a time with per-product SQL and a Redis `KEYS` scan. The optimized path (`applyDynamicPricingBatch(..., optimized=true)`) uses:

- 500-product chunks,
- JDBC batch updates for products, price history, and outbox rows,
- `deleteAll` key eviction instead of prefix scans,
- one trending-cache invalidation per batch.

| Workload         |                 Naive |                                                   Optimized |
| :--------------- | --------------------: | ----------------------------------------------------------: |
| 1,000 products   |  `8.25 s` (`121.2/s`) |                             `0.25–0.50 s` (`2,016–3,953/s`) |
| 10,000 products  | `89.45 s` (`111.8/s`) |                             `2.68–3.16 s` (`3,168–3,730/s`) |
| 100,000 products |              not used | `28.5–33.2 s` (`2,918–3,397/s`), `582` SQL batch statements |

At 100k products, concurrent browsing p95 rose by about `+32 ms` (`160.08 ms` overall), and the outbox drained `81,500` pending rows in `60.1 s`. The batching work is therefore a throughput improvement, not a claim that repricing 100k products is free.

### Business-value simulation

A deterministic simulator (`30` seeds × `90` days × `1,000` products = `2.7M` product-days per regime) compares STATIC pricing with the real strategy under a Poisson demand model.

| Elasticity |    Revenue Δ |     Margin Δ | Stockout days (static → dynamic) |
| :--------- | -----------: | -----------: | -------------------------------: |
| `0.5`      | **`-0.46%`** | **`-2.56%`** |                  `630.6 → 609.6` |
| `1.0`      | **`+0.18%`** | **`-1.94%`** |                  `642.7 → 607.2` |
| `1.5`      | **`+0.77%`** | **`-1.37%`** |                  `636.1 → 590.6` |
| `2.0`      | **`+1.44%`** | **`-0.76%`** |                  `642.1 → 575.3` |

The honest conclusion: in elastic regimes the strategy raises revenue and reduces stockouts, but because it is a rule-based heuristic rather than a margin-optimizing elasticity solver, **gross margin declines across every regime** (`-0.76%` to `-2.56%`). The simulator reproduced identically on re-run; raw output is in [`benchmarks/part2-pricing-simulation.json`](benchmarks/part2-pricing-simulation.json).

---

## Reliability and Event Pipeline

### Transactional outbox

Business rows and outbox rows are committed in the same PostgreSQL transaction. `OutboxPublisher` then polls pending rows with `ORDER BY id ASC LIMIT 200 FOR UPDATE SKIP LOCKED`, publishes them, and marks them `PUBLISHED`. Failures increment a retry counter and schedule the next attempt.

This removes the classic dual-write failure mode: a committed order cannot be lost because Kafka was temporarily unavailable.

### Idempotent consumers

Consumers insert into `processed_events` with `ON CONFLICT DO NOTHING` inside the same transaction as their business writes. Redelivery therefore becomes a no-op instead of a duplicate counter increment.

Order creation additionally accepts an `Idempotency-Key` header and enforces it with a unique constraint, so retried checkout requests do not create duplicate orders.

### Retries and dead letters

`DefaultErrorHandler` uses an in-memory fixed backoff (2 retries, 200 ms apart) and a `DeadLetterPublishingRecoverer` that routes failures to `<topic>-dlt`.

Topics defined in `KafkaConfig`: `user-events`, `user-events-dlt`, `price-events`, `price-events-dlt`, and `order-events`.

### Concurrency and invariants

- Stock deduction uses an atomic conditional `UPDATE ... WHERE stock_quantity >= ?`.
- A database `CHECK (stock_quantity >= 0)` backstops the application logic.
- Price bounds and unique constraints are enforced in PostgreSQL, not only in services.
- `OversellAndIdempotencyIntegrationTest` runs concurrent checkouts and verifies no oversell.
- `OutboxChaosIntegrationTest` pauses Kafka, performs `1,000` operations, resumes the broker, and verifies zero lost events and zero double-counted statistics.

### Retention

`OutboxRetentionJob` removes `PUBLISHED` outbox rows and old `processed_events` rows in batches, backed by the `V6` indexes. The default retention window is 7 days.

### Known limitations

- There is **no consumer** for `order-events` and no `order-events-dlt` topic bean yet.
- Strict global ordering is not guaranteed when multiple outbox publishers run concurrently; rows locked by one instance are skipped by another.
- `RecommendationConsumer` only deduplicates events that carry an `idempotencyKey`; the other consumers fall back to an event id or payload hash.
- The Compose stack runs a single Kafka broker with replication factor `1`; broker loss pauses delivery while PostgreSQL buffers pending outbox rows.

---

## Data Model and Migrations

```mermaid
erDiagram
    USERS ||--o{ CARTS : owns
    USERS ||--o{ ORDERS : places
    USERS ||--o{ WISHLISTS : saves
    USERS ||--o{ REVIEWS : writes
    USERS ||--o{ USER_EVENTS : triggers
    USERS ||--o{ USER_PRODUCT_FEATURES : develops
    USERS ||--o{ USER_RECOMMENDATIONS : receives
    USERS ||--o{ REFRESH_TOKENS : holds

    PRODUCTS ||--o{ PRODUCT_IMAGES : contains
    PRODUCTS ||--o{ PRODUCT_ATTRIBUTES : defines
    PRODUCTS ||--o| PRODUCT_STATISTICS : tracks
    PRODUCTS ||--o{ CART_ITEMS : included_in
    PRODUCTS ||--o{ ORDER_ITEMS : ordered_as
    PRODUCTS ||--o{ WISHLISTS : bookmarked_in
    PRODUCTS ||--o{ REVIEWS : reviewed_by
    PRODUCTS ||--o{ PRICE_HISTORY : records
    PRODUCTS ||--o{ USER_PRODUCT_FEATURES : has
    PRODUCTS ||--o{ USER_RECOMMENDATIONS : recommended

    CARTS ||--o{ CART_ITEMS : holds
    ORDERS ||--o{ ORDER_ITEMS : contains
    ORDERS ||--|| PAYMENTS : settled_by

    USERS {
        bigint id PK
        varchar email UK
        varchar password
        varchar role
        boolean enabled
    }
    PRODUCTS {
        bigint id PK
        varchar sku UK
        varchar name
        numeric base_price
        numeric current_price
        int stock_quantity
        boolean active
        varchar category
        varchar brand
        tsvector search_vector
    }
    ORDERS {
        bigint id PK
        varchar order_number UK
        bigint user_id FK
        numeric total_amount
        varchar order_status
    }
    PAYMENTS {
        bigint id PK
        bigint order_id FK
        varchar transaction_id UK
        varchar payment_status
    }
    USER_PRODUCT_FEATURES {
        bigint user_id PK,FK
        bigint product_id PK,FK
        int view_count
        int cart_count
        int purchase_count
        int wishlist_count
        timestamp last_interaction
    }
    USER_RECOMMENDATIONS {
        bigint id PK
        bigint user_id FK
        bigint product_id FK
        double score
        int rank
    }
    OUTBOX_EVENTS {
        bigint id PK
        varchar topic
        varchar payload
        varchar status
        int retry_count
    }
```

### Table groups

- **Identity:** `users`, `refresh_tokens`.
- **Catalog:** `products`, `product_images`, `product_attributes`, `product_statistics`, `price_history`.
- **Commerce:** `carts`, `cart_items`, `wishlists`, `orders`, `order_items`, `payments`, `reviews`.
- **Recommendations:** `user_events`, `user_product_features`, `user_recommendations`, `recommendation_cache`.
- **Reliability:** `outbox_events`, `processed_events`.

### Flyway migrations

| Version | Purpose                                     |
| :------ | :------------------------------------------ |
| `V1`    | Initial schema                              |
| `V2`    | User-event idempotency key                  |
| `V3`    | Reliability and pricing invariants          |
| `V4`    | Full-text search vector and trigram indexes |
| `V5`    | Refresh-token table                         |
| `V6`    | Browse, outbox, and processed-event indexes |

Hibernate runs with `ddl-auto: validate`; schema changes are made through Flyway only.

---

## Security

### Implemented controls

- **Stateless JWT authentication** — HMAC-SHA256 access tokens (15-minute default) and refresh tokens (7-day default).
- **Refresh-token rotation and reuse detection** — tokens are stored as SHA-256 hashes in `refresh_tokens`; reusing a revoked token revokes the user's entire active token family.
- **Logout** — `POST /api/v1/auth/logout` revokes the presented refresh token.
- **Token-type enforcement** — access tokens are rejected on the refresh endpoint and refresh tokens are rejected on API routes.
- **Fail-fast secret validation** — startup fails if `JWT_SECRET` is missing or shorter than 32 bytes. No hardcoded fallback exists in `application.yaml`.
- **Password hashing** — BCrypt via Spring Security.
- **Auth rate limiting** — `AuthRateLimitFilter` limits login, registration, and refresh requests per client IP (30 requests / 60 seconds by default) and returns `429` with `Retry-After`.
- **Role-based authorization** — product mutations and pricing recalculation require `ADMIN`; catalog and recommendation reads are available to authenticated users; selected recommendation endpoints are public.
- **CORS** — explicit allowed origins for the frontend.
- **SQL injection resistance** — parameterized JPA/Hibernate queries and JDBC templates.
- **Input validation** — `@Valid` request DTOs plus a centralized `GlobalExceptionHandler` returning consistent JSON errors.

### Deployment notes

- `/actuator/**` is currently public to support Prometheus scraping and container health checks. Restrict it at the network or reverse-proxy layer before exposing the service.
- A development admin account is seeded on first boot (`admin@gmail.com` / `admin`). Remove or rotate it outside local development.
- Payments are simulated; no card data or external gateway credentials are handled.
- `AdminController` is scaffolded but commented out.
- Production secret management (Vault, AWS Secrets Manager) is not wired in.

---

## Observability

- Spring Boot Actuator exposes `health`, `info`, `metrics`, and `prometheus`.
- Micrometer publishes HTTP percentile histograms (`http.server.requests`).
- Custom gauges track outbox events by status (`PENDING`, `PUBLISHED`, `FAILED`).
- Prometheus scrapes the backend at `/actuator/prometheus`.
- Grafana is provisioned with the `PriceIQ Overview` dashboard from `monitoring/grafana/dashboards/priceiq-overview.json`.
- Docker health checks gate startup on PostgreSQL, Redis, and Kafka readiness.

```bash
curl http://localhost:8081/actuator/health
curl http://localhost:8081/actuator/prometheus | head
```

---

## Testing and CI

The suite deliberately mixes fast unit tests with real-infrastructure integration tests. Invariants that depend on PostgreSQL behavior are tested against PostgreSQL, not an in-memory substitute.

| Layer                        | Classes |  Tests | What it verifies                                                         |
| :--------------------------- | ------: | -----: | :----------------------------------------------------------------------- |
| Context                      |       1 |      1 | Spring context boots against PostgreSQL                                  |
| Unit                         |       6 |     18 | Cart, product, recommendation, scoring, Redis cache, pricing strategy    |
| Controller                   |       2 |      5 | MockMvc routing, validation, response mapping                            |
| Security                     |       2 |     12 | JWT rotation, rate limiting, RBAC, event/statistics consistency          |
| Evaluation                   |       1 |      1 | Offline recommendation precision                                         |
| Benchmark                    |       2 |      2 | Search plan/timing and consumer write reduction                          |
| Integration (Testcontainers) |       4 |      6 | Database invariants, dynamic pricing, outbox chaos, oversell/idempotency |
| **Default suite**            |  **18** | **45** | Runs in `mvn -B test`                                                    |
| Tagged benchmarks            |       2 |      2 | Redis cache comparison and pricing simulation (`@Tag("benchmark")`)      |

### Run the default suite

```bash
cd priceiq-backend
mvn -B test
```

Requirements: PostgreSQL on `localhost:5432` (database `PriceIQ`, default `postgres` / `123456`) and a reachable Docker daemon for Testcontainers. The CI workflow provisions PostgreSQL automatically.

### Run the tagged benchmarks

```bash
cd priceiq-backend
mvn -B test \
  -Dtest='RedisCacheBenchmarkIntegrationTest,PricingSimulationEvaluatorTest' \
  -Dtest.excludedGroups=
```

`pom.xml` sets `test.excludedGroups=benchmark`. Override it with `-Dtest.excludedGroups=` (empty value); `-DexcludedGroups=""` selects zero tests because Surefire reads the property from the POM.

### Frontend

```bash
cd priceiq-frontend
npm ci
npm run build
```

The production build currently emits ~`304 kB` JS (`96 kB` gzip) and ~`50 kB` CSS (`10 kB` gzip). The catalog was manually audited with Lighthouse at **100** for Accessibility, Best Practices, and SEO. There is no automated UI test suite yet.

### CI

[`.github/workflows/ci.yml`](.github/workflows/ci.yml) runs on pushes and pull requests to `main`/`master`:

- JDK 21 (Temurin) with Maven cache,
- a `postgres:16` service with a health check,
- `mvn -B test` from `priceiq-backend`.

Latest verified run on `99e2eb7`: **45 tests, 0 failures, 0 errors**, `BUILD SUCCESS`.

---

## Measured Results

Full methodology, plan output, and raw artifacts are in [`PROJECT_TECHNICAL_DOCUMENTATION.md`](PROJECT_TECHNICAL_DOCUMENTATION.md).

### PostgreSQL search

| Workload                                                           |                   Before |                                          After |       Gain |
| :----------------------------------------------------------------- | -----------------------: | ---------------------------------------------: | ---------: |
| `COUNT(*)` for `Samsung` (100k rows, median of 3)                  | `55.611 ms` (`Seq Scan`) | `8.531 ms` (`BitmapOr` over FTS + trigram GIN) |  **6.52×** |
| `ProductSearchBenchmarkTest` (equivalent result sets, median of 3) | `32.291 ms` (`Seq Scan`) |  `2.488 ms` (`BitmapOr` over both GIN indexes) | **12.98×** |
| Production top-10 relevance query (`ts_rank` + `LIMIT 10`)         |                        — |                                     `2.462 ms` |          — |

The benchmark compares equivalent workloads. An earlier version added `ORDER BY id LIMIT 10` to the unindexed query, which PostgreSQL satisfied with a primary-key scan and early exit — an invalid comparison that failed in CI. The rewritten test asserts the plan shape and rejects that shortcut.

### Recommendations and cache

| Metric                                         |                     Before |                             After |
| :--------------------------------------------- | -------------------------: | --------------------------------: |
| SQL writes per 1,000 events                    |                    `9,750` |                `14` (**-99.86%**) |
| Recommendation recomputations                  |                    `1,000` |                  `100` (**-90%**) |
| JDBC batches                                   |                          — |                              `12` |
| `Precision@5`                                  |        `0.0052` (trending) | `0.0249` default / `0.0258` tuned |
| `Precision@10`                                 |        `0.0073` (trending) | `0.0275` default / `0.0258` tuned |
| Redis p95, isolated (200 iterations)           | `24.830 ms`, `142.4 req/s` |        `12.338 ms`, `226.6 req/s` |
| Redis p50, full Compose stack (500 iterations) |  `56.895 ms` / `55.525 ms` |         `52.788 ms` / `54.534 ms` |

Redis timings are host-sensitive. Under the full Docker stack, p95 was `72.409 → 68.177 ms` and `72.002 → 70.801 ms`; one p95-only run inverted because of GC/scheduler pauses. The benchmark now asserts on p50 and throughput and still reports p95 for transparency.

### Load and latency

Controlled k6 run: 25 VUs, 30-second measured runs after a discarded 15-second warmup, median reported.

| Configuration                                                |        Throughput |     Overall p95 | Checkout error rate |
| :----------------------------------------------------------- | ----------------: | --------------: | ------------------: |
| Pre-fix (`current_all_on`)                                   |     `70.61 req/s` |     `197.66 ms` |             `1.83%` |
| Fixed (`fixed_all_on`: V6 indexes, pool 15, async telemetry) | **`76.29 req/s`** | **`151.42 ms`** |         **`0.00%`** |

The dominant bottleneck was HikariCP pool starvation: HTTP handlers, a 200-message sequential outbox publisher, and three Kafka consumers competed for 10 connections. `hikaricp_connections_acquire_seconds_sum` fell from `149.16 s` to `23.25 s` after the fixes. `spring.jpa.open-in-view=false`, read-only transaction hints, async non-critical telemetry, parallel outbox sends, a user-details cache, and the `V6` browse index addressed the rest.

> The A/B/C k6 toggles and the concurrent-pricing load run require backend restarts and mutate seeded data. They were recorded on 2026-12-11 and are intentionally not part of the default test suite.

---

## API Reference

All routes are prefixed with `/api/v1` except image upload (`/api/images`). Unless marked **Public**, requests require `Authorization: Bearer <access-token>`.

| Domain              | Endpoints                                                                                                                                                                                 | Access                                                |
| :------------------ | :---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | :---------------------------------------------------- |
| **Auth**            | `POST /auth/register`, `POST /auth/login`, `POST /auth/refresh-token`, `POST /auth/logout`                                                                                                | Public / refresh token                                |
| **Catalog**         | `GET /products`, `GET /products/{id}`, `GET /products/search`, `GET /products/facets`                                                                                                     | Authenticated                                         |
| **Catalog admin**   | `POST /products`, `PUT /products/{id}`, `DELETE /products/{id}`                                                                                                                           | `ADMIN`                                               |
| **Recommendations** | `GET /recommendations/feed` (authenticated); `GET /recommendations/similar/{id}`, `/fbt/{id}`, `/trending` (public)                                                                       | Mixed                                                 |
| **Cart**            | `GET /cart`, `POST /cart/add`, `PUT /cart/update-quantity/{itemId}`, `DELETE /cart/remove/{itemId}`, `DELETE /cart/clear`                                                                 | Authenticated                                         |
| **Wishlist**        | `GET /wishlist`, `POST /wishlist/add`, `DELETE /wishlist/remove/{productId}`                                                                                                              | Authenticated                                         |
| **Orders**          | `POST /orders`, `GET /orders`, `GET /orders/{orderId}`                                                                                                                                    | Authenticated                                         |
| **Payments**        | `POST /payments`, `GET /payments/{paymentId}`                                                                                                                                             | Authenticated                                         |
| **Pricing**         | `GET /prices/{productId}`, `GET /prices/{productId}/history` (authenticated); `POST /prices/{productId}/recalculate`, `PUT /prices/{productId}`, `POST /prices/recalculate-batch` (admin) | Mixed                                                 |
| **Reviews**         | `POST /reviews`, `GET /reviews/product/{productId}`                                                                                                                                       | Authenticated                                         |
| **Events**          | `POST /events`                                                                                                                                                                            | Authenticated; clients may submit only `PRODUCT_VIEW` |
| **Analytics**       | `GET /analytics/dashboard`, `GET /analytics/trending-products`, `GET /analytics/conversion-rate`                                                                                          | Authenticated                                         |
| **Images**          | `POST /images/upload`                                                                                                                                                                     | Authenticated                                         |

Interactive documentation: `http://localhost:8081/swagger-ui/index.html`.

### Example: login and search

```bash
TOKEN=$(curl -s -X POST http://localhost:8081/api/v1/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email":"admin@gmail.com","password":"admin"}' | jq -r '.accessToken')

curl -s "http://localhost:8081/api/v1/products/search?keyword=galaxy&page=0&size=5" \
  -H "Authorization: Bearer $TOKEN"
```

### Example: emit a client event

```bash
curl -X POST http://localhost:8081/api/v1/events \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  -d '{
    "productId": 14,
    "eventType": "PRODUCT_VIEW",
    "sessionId": "sess-9a8b7c6d",
    "metadata": "source=similar_carousel"
  }'
```

The event is persisted through the outbox path and processed asynchronously. Cart additions and purchases are emitted server-side; clients cannot forge them.

---

## Running Locally

### Option A — Docker Compose (recommended)

Requirements: Docker with Compose v2.

```bash
git clone https://github.com/Darshz-Prog/PriceIQ.git
cd PriceIQ

export JWT_SECRET="$(openssl rand -base64 48)"
docker compose up -d --build

# Optional: seed 100k products / 1M events / 10k orders
./scripts/seed/seed.sh
```

| Service         | URL / port                                    |
| :-------------- | :-------------------------------------------- |
| Storefront      | `http://localhost:5173`                       |
| Backend API     | `http://localhost:8081`                       |
| Swagger UI      | `http://localhost:8081/swagger-ui/index.html` |
| Actuator health | `http://localhost:8081/actuator/health`       |
| Prometheus      | `http://localhost:9090`                       |
| Grafana         | `http://localhost:3000`                       |
| PostgreSQL      | `localhost:5432` (`PriceIQ`)                  |
| Redis           | `localhost:6379`                              |
| Kafka           | `localhost:9092`                              |

If `psql` is not installed, seed through the container:

```bash
docker exec -i priceiq-postgres psql -U postgres -d PriceIQ < scripts/seed/seed_volume.sql
```

The Compose stack maps the frontend container to host port `5173`. Stop it before starting the Vite dev server on the same port.

### Option B — Local development

Requirements: JDK 21, Maven 3.8+, Node.js 18+, PostgreSQL 16, Redis 7, and Kafka 3.8. Docker is also needed for the Testcontainers integration tests.

```bash
# 1. Start infrastructure only
docker compose up -d postgres redis kafka

# 2. Backend
cd priceiq-backend
export JWT_SECRET="$(openssl rand -base64 48)"
mvn spring-boot:run

# 3. Frontend (separate terminal)
cd priceiq-frontend
npm ci
npm run dev
```

Flyway applies `V1`–`V6` automatically on backend startup. Hibernate validates the schema; it does not create tables.

A local admin is seeded on first boot: `admin@gmail.com` / `admin`. Change or remove it before exposing the environment.

### Trying the storefront

1. Open `http://localhost:5173` and register a new account, or sign in with the seeded admin.
2. Browse the catalog at `/`; filter by category, brand, price, and stock, or press `/` to focus search.
3. Open a product at `/products/:id` for similar products, frequently-bought-together items, and price context.
4. Add items to the cart or wishlist, then review `/cart` and complete the simulated checkout at `/checkout`.
5. Visit `/recommendations` for the precomputed personalized feed (new users see the trending fallback).

---

## Configuration

| Variable                                       | Scope    | Default                                    | Notes                                                       |
| :--------------------------------------------- | :------- | :----------------------------------------- | :---------------------------------------------------------- |
| `SERVER_PORT`                                  | Backend  | `8081`                                     | HTTP port                                                   |
| `SPRING_DATASOURCE_URL`                        | Backend  | `jdbc:postgresql://localhost:5432/PriceIQ` | JDBC URL                                                    |
| `DB_USERNAME` / `DB_PASSWORD`                  | Backend  | `postgres` / `123456`                      | Development defaults; override in production                |
| `DB_POOL_MAX_SIZE` / `DB_POOL_MIN_IDLE`        | Backend  | `15` / `5`                                 | HikariCP sizing                                             |
| `REDIS_HOST` / `REDIS_PORT` / `REDIS_PASSWORD` | Backend  | `localhost` / `6379` / empty               | Redis connection                                            |
| `KAFKA_BOOTSTRAP_SERVERS`                      | Backend  | `localhost:9092`                           | Broker list                                                 |
| `KAFKA_SECURITY_PROTOCOL`                      | Backend  | `PLAINTEXT`                                | `SASL_SSL` for managed clusters                             |
| `KAFKA_SASL_MECHANISM`                         | Backend  | `PLAIN`                                    | `SCRAM-SHA-256` when SASL is enabled                        |
| `KAFKA_USERNAME` / `KAFKA_PASSWORD`            | Backend  | empty                                      | SASL credentials                                            |
| `JWT_SECRET`                                   | Backend  | none                                       | **Required**, at least 32 bytes                             |
| `JWT_EXPIRATION`                               | Backend  | `900000` (15 min)                          | Access-token lifetime in ms                                 |
| `CACHE_PRODUCT_TTL_SECONDS`                    | Backend  | `300`                                      | Product-detail cache TTL                                    |
| `CACHE_TRENDING_TTL_SECONDS`                   | Backend  | `120`                                      | Trending cache TTL                                          |
| `CACHE_JITTER_RATIO`                           | Backend  | `0.20`                                     | TTL jitter to avoid synchronized expiry                     |
| `GOOGLE_CLIENT_ID` / `GOOGLE_CLIENT_SECRET`    | Backend  | `disabled-in-local`                        | OAuth2 placeholders; Google login is not enabled by default |
| `VITE_API_BASE_URL`                            | Frontend | `http://localhost:8081`                    | Build-time API base URL                                     |

Managed Kafka (for example, Aiven) can be used by setting `KAFKA_SECURITY_PROTOCOL=SASL_SSL`, `KAFKA_SASL_MECHANISM=SCRAM-SHA-256`, and placing the provider CA bundle at `priceiq-backend/src/main/resources/aiven-ca.pem`.

---

## Project Layout

```text
PriceIQ/
├── .github/workflows/ci.yml        # CI: JDK 21 + PostgreSQL 16 service + mvn test
├── benchmarks/                     # k6 summaries, pricing simulation, baseline evidence
├── docs/                           # API contract and design notes
├── monitoring/                     # Prometheus config + Grafana provisioning
├── scripts/
│   ├── k6/baseline.js              # load scenario
│   └── seed/                       # 100k-product / 1M-event SQL seeder
├── docker-compose.yml              # Postgres, Redis, Kafka, backend, frontend, Prometheus, Grafana
├── PROJECT_TECHNICAL_DOCUMENTATION.md
├── README.md
├── priceiq-backend/
│   ├── pom.xml
│   └── src/
│       ├── main/java/com/PriceIQ/PriceIQ/
│       │   ├── config/             # Security, JWT, rate limit, Kafka, Redis, async, metrics
│       │   ├── controller/         # REST endpoints
│       │   ├── dto/                # Request/response/event contracts
│       │   ├── entity/             # JPA domain model
│       │   ├── exception/          # Domain exceptions + global handler
│       │   ├── repository/         # Spring Data repositories
│       │   ├── security/           # UserDetails, auth entry point
│       │   ├── service/            # Domain services, consumers, pricing, recommendations
│       │   ├── specification/      # Dynamic product filters
│       │   └── util/               # User context helper
│       ├── main/resources/
│       │   ├── application.yaml
│       │   └── db/migration/       # Flyway V1..V6
│       └── test/java/com/PriceIQ/PriceIQ/
│           ├── controller/         # MockMvc
│           ├── integration/        # Testcontainers: invariants, chaos, oversell, cache
│           ├── pricing/            # pricing simulation benchmark
│           ├── recommendation/     # offline evaluation
│           ├── security/           # auth/event integration
│           └── service/            # unit and consumer benchmarks
└── priceiq-frontend/
    ├── src/
    │   ├── api/                    # Axios client and route helpers
    │   ├── components/             # UI primitives and layout
    │   ├── context/                # Auth/session state
    │   └── pages/                  # Catalog, product, cart, checkout, account
    ├── Dockerfile                  # Node build -> Nginx runtime
    └── package.json
```

### Frontend notes

The storefront uses a warm "field ledger" visual system (paper texture, serif display type, monospace metadata) rather than a generic dashboard template. It includes keyboard-first search (`/`), visible focus rings, skip links, non-color price-delta indicators, loading skeletons, and empty states. Product images fall back to generated specimen plates when no media exists.

---

## Roadmap and Known Gaps

### Completed

- [x] Spring Boot 3 / Java 21 application with layered architecture.
- [x] PostgreSQL schema managed by Flyway, with `ddl-auto: validate`.
- [x] JWT authentication, refresh-token rotation, reuse detection, and logout.
- [x] Catalog filtering, full-text search, facets, product media, and attributes.
- [x] Cart, wishlist, orders, payments, and reviews.
- [x] Transactional outbox with retries, DLT, deduplication, and retention.
- [x] Kafka consumers for activity, analytics, recommendations, and price changes.
- [x] Personalized, similar, frequently-bought-together, and trending recommendations.
- [x] Redis caching with TTL jitter and targeted invalidation.
- [x] Dynamic pricing with history, bounds, manual override, and batch optimization.
- [x] Testcontainers integration tests, concurrency tests, and chaos recovery tests.
- [x] Docker Compose stack and GitHub Actions CI.
- [x] Prometheus metrics and provisioned Grafana dashboard.
- [x] Responsive React storefront with accessible interaction patterns.

### Next

- [ ] Real payment gateway integration (Stripe/Razorpay) with webhook verification.
- [ ] `order-events` consumer and DLT topic.
- [ ] Admin console for catalog, pricing weights, and user roles.
- [ ] Read replicas for catalog/search traffic.
- [ ] Avro schemas and a schema registry for event evolution.
- [ ] `pgvector` embeddings for semantic similarity.
- [ ] OpenTelemetry distributed tracing.
- [ ] Multi-broker Kafka and multi-publisher ordering guarantees.
- [ ] Frontend end-to-end tests (Playwright) and visual regression checks.

### Explicit constraints

- Payment processing is simulated.
- `AdminController` is commented out; admin capabilities currently exist through secured product/pricing endpoints and the seeded admin user.
- `/actuator/**` is public for scraping and health checks.
- The default local admin password is intentionally simple and must be rotated.
- Benchmarks on a shared Docker host are noisy; p50 and relative improvements are the stable signals.

---

## Engineering Notes

These are the decisions worth discussing in a design review:

1. **Outbox over dual writes.** Publishing to Kafka inside the HTTP transaction would make checkout depend on broker availability. Writing an outbox row in the same transaction keeps the database as the source of truth.
2. **At-least-once plus idempotency over exactly-once.** Kafka delivery is at-least-once; a `processed_events` table and conditional upserts make redelivery harmless and keep the design portable.
3. **Precompute recommendations instead of joining at read time.** Feed latency becomes an indexed lookup; the cost moves to asynchronous consumers, where it belongs.
4. **Batch and debounce consumer work.** Aggregating 1,000 events into a handful of JDBC batches cut writes by 99.86% without changing ranking behavior.
5. **Measure the right workload.** The search benchmark was rewritten after discovering that `ORDER BY id LIMIT 10` let PostgreSQL bypass the sequential scan entirely. Equivalent result sets and plan assertions matter more than a convenient timing.
6. **Use the database for invariants.** Oversell prevention, price bounds, unique reviews, and order idempotency are enforced in PostgreSQL as well as in services.
7. **Document the unflattering result.** Dynamic pricing improves revenue in elastic regimes but reduces margin across all tested regimes. Reporting that is more useful than hiding it.
8. **Keep benchmark assertions robust.** The Redis benchmark now asserts on p50 and throughput because p95 inverted under host contention; p95 is still printed for transparency.

---

## Contributing

Contributions, bug reports, and design discussions are welcome.

1. Fork the repository and create a feature branch.
2. Keep changes focused and add tests for behavior changes.
3. Run the backend suite (`cd priceiq-backend && mvn -B test`) and the frontend build (`cd priceiq-frontend && npm run build`).
4. Open a pull request describing the problem, the approach, and the verification performed.

For larger changes, open an issue first so the design can be discussed before implementation.

---

## License and Author

No formal open-source license is declared. The repository is shared for learning and portfolio review; please open an issue before commercial reuse.

Just Use and Give FeedBack here, if you found anything then just ping the issue tab.
