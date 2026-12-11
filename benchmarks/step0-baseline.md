# Step 0 — Performance Baseline (Before Optimization)

**Date:** 2026-12-11  
**Target:** Local Spring Boot (`localhost:8081`) + Local PostgreSQL (`PriceIQ`) + Local Apache Kafka 4.1.0 (KRaft)  
**Dataset:** Coherent v2 Seed (`scripts/seed/seed_volume.sql`) — 15 categories, 45 brands, 60 product types  
**Load Generator:** `k6 v0.55.0` (`scripts/k6/baseline.js`) — 25 max VUs, 15s ramp-up + 2m steady state + 10s ramp-down (`2m25s` total)  
**Raw Summary:** [`benchmarks/step0-k6-summary.json`](./step0-k6-summary.json)

---

## 1. Seeded Database Volume (`scripts/seed/seed_volume.sql`)

| Table | Seeded Rows | Post-Run Rows (after k6) |
| :--- | ---: | ---: |
| `users` | 1,000 (`+1` admin) | 1,001 |
| `products` | 100,000 | 100,000 |
| `product_statistics` | 100,000 | 100,000 |
| `orders` | 10,000 | 11,172 |
| `order_items` | 20,000 | 21,178 |
| `user_events` | 1,000,000 | 1,009,634 |
| `user_recommendations` | 20,000 | 20,000 |

---

## 2. k6 Load Test Results (25 VUs, 4 Concurrent Flows)

- **Total HTTP Requests:** `12,343` (`82.56 req/s`)
- **Total Iterations:** `11,139` (`74.51 iter/s`)
- **Overall `http_req_duration`:** avg `79.69ms` | p50 `99.94ms` | p90 `135.55ms` | p95 `148.37ms` | max `1.59s`
- **Overall `http_req_failed`:** `0.05%` (`6 / 12343`)

| Flow | Share (VUs) | Iterations | Avg | p50 (med) | p90 | p95 | Max | Error Rate |
| :--- | :--- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| **Browse** (`GET /api/v1/products`) | 40% (10 VUs) | 4,088 | 124.74ms | 116.03ms | 145.92ms | 163.62ms | 1.59s | 0.00% (0/4088) |
| **Search** (`GET /api/v1/products/search`) | 25% (6 VUs) | 2,461 | 124.38ms | 117.39ms | 147.17ms | 160.68ms | 1.52s | 0.00% (0/2461) |
| **Feed** (`GET /api/v1/recommendations/feed`) | 25% (6 VUs) | 3,412 | 33.69ms | 27.01ms | 46.32ms | 59.22ms | 1.53s | 0.00% (0/3412) |
| **Checkout** (`POST /cart/add` + `POST /orders`) | 10% (3 VUs) | 1,178 | 41.55ms | 31.00ms | 55.00ms | 69.00ms | 1.59s | 0.51% (6/1178) |

---

## 3. PostgreSQL Query Baseline (`EXPLAIN (ANALYZE, BUFFERS)`)

### Search `COUNT(*)` (`findByNameContainingIgnoreCase` pagination count query)
```sql
EXPLAIN (ANALYZE, BUFFERS)
SELECT COUNT(*) FROM products WHERE UPPER(name) LIKE UPPER('%Samsung%');
```
```
Aggregate  (cost=7049.02..7049.03 rows=1 width=8) (actual time=102.588..102.590 rows=1.00 loops=1)
  Buffers: shared hit=5549
  ->  Seq Scan on products  (cost=0.00..7049.00 rows=10 width=0) (actual time=0.061..102.353 rows=2223.00 loops=1)
        Filter: (upper((name)::text) ~~ '%SAMSUNG%'::text)
        Rows Removed by Filter: 97777
        Buffers: shared hit=5549
Planning Time: 0.477 ms
Execution Time: 102.685 ms
```
- **Observation:** Every paginated `/search` request triggers a full `Seq Scan on products` (`5,549` buffer hits, `97,777` rows filtered out, `102.69ms` just for `COUNT(*)`), plus synchronous `eventService.trackEvent()` DB + Kafka writes.
