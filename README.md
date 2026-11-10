# PriceIQ

**Event-Driven E-Commerce Platform with an Asynchronous Product Recommendation Engine**

PriceIQ is a full-stack, distributed-ready e-commerce platform engineered to combine classic catalog, cart, and order workflows with an event-driven recommendation engine. Built on Java 21, Spring Boot 3, Apache Kafka, PostgreSQL, and React, PriceIQ captures real-time user telemetry—such as product views, cart interactions, and purchases—and processes them through asynchronous Kafka consumer groups to calculate personalized product feeds, content-based similarities, frequently-bought-together bundles, and trending items.

[![Java](https://img.shields.io/badge/Java-21-007396?style=flat-square&logo=openjdk&logoColor=white)](https://openjdk.org/projects/jdk/21/)
[![Spring Boot](https://img.shields.io/badge/Spring_Boot-3.4.4-6DB33F?style=flat-square&logo=springboot&logoColor=white)](https://spring.io/projects/spring-boot)
[![Apache Kafka](https://img.shields.io/badge/Apache_Kafka-3.8-231F20?style=flat-square&logo=apachekafka&logoColor=white)](https://kafka.apache.org/)
[![PostgreSQL](https://img.shields.io/badge/PostgreSQL-16-4169E1?style=flat-square&logo=postgresql&logoColor=white)](https://www.postgresql.org/)
[![React](https://img.shields.io/badge/React-18-61DAFB?style=flat-square&logo=react&logoColor=black)](https://react.dev/)
[![Vite](https://img.shields.io/badge/Vite-6-646CFF?style=flat-square&logo=vite&logoColor=white)](https://vitejs.dev/)
[![Tailwind CSS](https://img.shields.io/badge/Tailwind_CSS-3.4-06B6D4?style=flat-square&logo=tailwindcss&logoColor=white)](https://tailwindcss.com/)
[![License](https://img.shields.io/badge/License-Unspecified-lightgrey?style=flat-square)](LICENSE)

---

## Development Status

> **Notice: PriceIQ is currently under active engineering development.**
>
> Core architectural components—including product catalog management, JWT-based authentication, user interaction telemetry, Kafka-driven asynchronous stream processing, and multi-signal recommendation scoring—are implemented and verified. Certain advanced modules (such as Redis distributed caching, dynamic pricing algorithms, administrative tooling, and production database migration tooling) are in progress or scheduled on the engineering roadmap.
>
> Architectural decisions and API schemas may continue to evolve as system throughput and recommendation accuracy are refined. Technical discussions, bug reports, algorithmic proposals, and pull requests are welcome.

---

## Table of Contents

- [Overview](#overview)
- [Key Features](#key-features)
- [System Architecture](#system-architecture)
- [Technology Stack](#technology-stack)
- [Backend Architecture and Engineering Decisions](#backend-architecture-and-engineering-decisions)
- [Event-Driven Architecture](#event-driven-architecture)
- [Recommendation System](#recommendation-system)
- [Database Design](#database-design)
- [API Documentation](#api-documentation)
- [Project Structure](#project-structure)
- [Installation and Local Setup](#installation-and-local-setup)
- [Environment Variables](#environment-variables)
- [Usage Guide](#usage-guide)
- [Testing](#testing)
- [Performance and Scalability](#performance-and-scalability)
- [Security](#security)
- [Roadmap and Development Progress](#roadmap-and-development-progress)
- [Future Improvements and Engineering Ideas](#future-improvements-and-engineering-ideas)
- [Contributing and Collaboration](#contributing-and-collaboration)
- [License](#license)
- [Contact and Author](#contact-and-author)

---

## Overview

Modern e-commerce architectures require more than static database queries and CRUD operations. They require responsive user experiences capable of adapting to immediate customer intent without degrading core transactional latency.

PriceIQ addresses this challenge through a decoupled architecture:

1. **Transactional E-Commerce Workflows:** Standard retail flows—catalog search, product filtering, cart mutations, order creation, and payment verification—run synchronously through a high-performance Spring Boot REST API backed by PostgreSQL.
2. **Asynchronous Interaction Streaming:** User behavior signals (`PRODUCT_VIEW`, `ADD_TO_CART`, `PURCHASE`, `ADD_TO_WISHLIST`, etc.) are captured and published to Apache Kafka without delaying client HTTP response cycles.
3. **Decoupled Recommendation Processing:** Independent Kafka consumer groups consume event streams to maintain real-time user-product affinity matrices, pre-calculate personalized feeds, update product engagement counters, and derive co-purchase graphs.

### Primary Engineering Objectives

- **Decoupled Workloads:** Prevent compute-intensive recommendation algorithms and analytics writes from contending with core checkout and browsing database transactions.
- **Explainable Recommendation Scoring:** Implement clear, deterministic scoring models combining implicit behavioral signals, logarithmic recency decay, and global trend normalization before introducing opaque machine learning pipelines.
- **Resilient Delivery:** Ensure that transient broker outages or telemetry consumer backpressure do not compromise customer purchases or catalog browsing.
- **Extensible Architecture:** Establish clean domain boundaries, allowing recommendation scoring strategies or external machine learning inference microservices to be plugged in via standard interfaces.

---

## Key Features

The following matrix outlines the operational state of PriceIQ features based on repository inspection:

### E-Commerce Features

- **Product Catalog and Discovery (Implemented):** Paginated product listing with dynamic JPA Specification filtering by category, brand, minimum price, maximum price, and sorting.
- **Product Search (Implemented):** Keyword-based multi-field search across product names and descriptions.
- **Product Details and Media (Implemented):** Detailed view supporting multiple product images, primary image flags, display order, and custom product attributes (key-value specifications).
- **Cart Management (Implemented):** User cart lifecycle supporting add-to-cart, quantity increments/decrements, item removal, and full cart clearing.
- **Wishlist Management (Implemented):** Product bookmarking per authenticated user with duplicate prevention.
- **Customer Reviews and Ratings (Implemented):** User product reviews with numeric rating (1–5), comment submission, and automatic aggregate rating updates.
- **Order Processing (Implemented):** Multi-item order creation calculating subtotal, taxes, shipping charges, and generating unique order numbers.
- **Payment Processing (Partially Implemented):** Payment entity recording transaction IDs, payment methods (`CARD`, `UPI`, `NET_BANKING`, `WALLET`, `CASH_ON_DELIVERY`), and updating status (`PENDING`, `SUCCESS`, `FAILED`). Direct payment gateway integrations (e.g., Stripe/Razorpay) remain simulated.
- **Dynamic Pricing (In Progress / Commented Out):** `PriceController` and `PricingAlgorithmServiceImpl` contain rule-based price fluctuation algorithms based on inventory stock levels and demand factors, currently pending algorithmic validation.

### Recommendation Features

- **Personalized Feed (`/api/v1/recommendations/feed`) (Implemented):** Asynchronously pre-computed top-N recommendations tailored to each user's behavioral history, reading directly from `user_recommendations` with zero Kafka query overhead.
- **Cold-Start Fallback (Implemented):** New or unauthenticated users automatically receive global trending recommendations when personalized history is unavailable.
- **Content-Based Similarity (`/api/v1/recommendations/similar/{id}`) (Implemented):** Real-time candidate evaluation combining brand affinity, relative price proximity, and attribute Jaccard overlap.
- **Frequently Bought Together (`/api/v1/recommendations/fbt/{id}`) (Implemented):** Basket analysis evaluating historical co-purchases from order line items with category-popularity fallback.
- **Trending Products (`/api/v1/recommendations/trending`) (Implemented):** Global engagement ranking calculated via weighted activity metrics (`views * 1 + carts * 3 + purchases * 10`).
- **External Machine Learning Inference Service (Planned):** Dedicated inference client interface (`MlServiceClient`) scaffolded for future integration with Python/FastAPI ML services.

### Backend Engineering

- **Layered Architecture (Implemented):** Strict separation of concerns between Controller, Service, Repository, DTO, and Domain Entity layers.
- **JWT Authentication and Authorization (Implemented):** Stateless authentication via short-lived access tokens and refresh tokens signed with HMAC-SHA256.
- **Event-Driven Telemetry (Implemented):** Non-blocking event publishing to Kafka topic `user-events` with custom consumer groups.
- **Centralized Exception Handling (Implemented):** `GlobalExceptionHandler` mapping domain exceptions (`ResourceNotFoundException`, `InvalidRequestException`, `PaymentFailedException`) to standardized JSON responses.
- **Database Schema Management (In Progress):** Managed via Hibernate `ddl-auto: update`. Production-grade Flyway migrations are scheduled.
- **Distributed Caching (In Progress):** `spring-boot-starter-data-redis` integrated into dependencies; `RedisConfig` and `RedisCacheServiceImpl` scaffolded for cache hydration.

---

## System Architecture

PriceIQ follows a decoupled, event-driven monolith pattern. Core business entities and synchronous client workflows reside within the primary Spring Boot application, while behavioral events are dispatched across Apache Kafka to trigger asynchronous updates.

```mermaid
flowchart TD
    subgraph ClientLayer["Client Layer"]
        SPA["React 18 + Vite SPA<br/>(Tailwind CSS, Axios Interceptors)"]
    end

    subgraph APILayer["Spring Boot Application Layer (Port 8081)"]
        GW["REST API Controllers<br/>(Auth, Products, Cart, Orders, Recs)"]
        SEC["Spring Security Filter Chain<br/>(OncePerRequest JwtFilter)"]
        SVC["Service Layer<br/>(ProductService, CartService, OrderService)"]
        PROD["KafkaProducerService<br/>(user-events topic)"]
        REC_SVC["RecommendationService<br/>(Feed, Similar, FBT, Trending)"]
    end

    subgraph EventStream["Apache Kafka Broker"]
        TOPIC["Topic: user-events<br/>(3 Partitions, SASL_SSL / Scram-SHA-256)"]
    end

    subgraph ConsumerGroups["Asynchronous Consumer Groups"]
        C_REC["RecommendationConsumer<br/>Group: recommendation-service<br/>(Upserts features & re-ranks top 20)"]
        C_STAT["AnalyticsConsumer<br/>Group: analytics-service<br/>(Aggregates product_statistics)"]
        C_ACT["ActivityConsumer<br/>Group: activity-db-service<br/>(Appends raw user_events history)"]
    end

    subgraph StorageLayer["Data Storage Layer"]
        PG[("PostgreSQL Database<br/>(Neon / Local / Cloud)")]
        TABLES["Tables:<br/>• products, product_images, product_attributes<br/>• users, carts, cart_items, orders, order_items<br/>• user_events (canonical stream)<br/>• product_statistics (pre-aggregated counters)<br/>• user_product_features (affinity matrix)<br/>• user_recommendations (pre-computed feed)"]
    end

    SPA -->|HTTP REST / JWT Bearer| SEC
    SEC --> GW
    GW --> SVC
    GW --> REC_SVC

    SVC -->|Write / Read| PG
    REC_SVC -->|Fast Read Stored Recs| PG

    SVC -.->|Async Event Dispatch| PROD
    PROD -->|Non-blocking Send| TOPIC

    TOPIC --> C_REC
    TOPIC --> C_STAT
    TOPIC --> C_ACT

    C_REC -->|Upsert Affinity & Recs| PG
    C_STAT -->|Update Aggregate Counters| PG
    C_ACT -->|Append Raw Telemetry| PG
```

### Component Responsibilities

1. **Client Layer (React SPA):** Handles presentation, client-side routing, and JWT persistence in browser storage. Axios interceptors attach authorization headers and propagate interaction events.
2. **Security Layer (`JwtFilter`):** Intercepts incoming requests, validates HMAC-signed tokens, and populates the `SecurityContextHolder` with authenticated user details.
3. **Core Services:** Execute domain operations within transactional boundaries (`@Transactional`) and emit events to `KafkaProducerService`.
4. **Kafka Event Pipeline:** Acts as a high-throughput buffer decoupling client-facing APIs from telemetry processing.
5. **Consumer Pipeline:**
   - `RecommendationConsumer`: Updates per-user interaction counts and recomputes top-20 candidate products.
   - `AnalyticsConsumer`: Maintains atomic counters (`viewCount`, `cartCount`, `purchaseCount`) in `product_statistics`.
   - `ActivityConsumer`: Appends an immutable audit record into `user_events`.

---

## Technology Stack

| Layer                  | Technology                  | Version      | Engineering Rationale                                                                                                      |
| :--------------------- | :-------------------------- | :----------- | :------------------------------------------------------------------------------------------------------------------------- |
| **Backend Runtime**    | Java OpenJDK                | 21 (LTS)     | Modern language features (records, pattern matching, enhanced virtual thread readiness) with enterprise long-term support. |
| **Backend Framework**  | Spring Boot                 | 3.4.4        | Robust ecosystem providing auto-configured dependency injection, transactions, and unified data abstractions.              |
| **Security**           | Spring Security + JJWT      | 6.x / 0.12.5 | Stateless authentication via standard JSON Web Tokens, mitigating server session state overhead.                           |
| **Database**           | PostgreSQL                  | 16+          | Enterprise relational integrity, ACID transactions, robust foreign keys, and support for JSONB/text attributes.            |
| **ORM / Persistence**  | Spring Data JPA / Hibernate | 6.x          | Type-safe repository abstractions and dynamic filtering via `JpaSpecificationExecutor`.                                    |
| **Event Streaming**    | Apache Kafka / Spring Kafka | 3.8.x        | High-throughput distributed log enabling multiple independent consumer groups to process telemetry at their own pace.      |
| **API Documentation**  | Springdoc OpenAPI UI        | 2.8.5        | Auto-generated OpenAPI 3.1 contract and interactive Swagger UI documentation directly from controller annotations.         |
| **Frontend Framework** | React                       | 18.3.1       | Declarative component architecture with virtual DOM diffing for rapid UI updates.                                          |
| **Build Tooling (UI)** | Vite                        | 6.4.4        | Fast Hot Module Replacement (HMR) and optimized Rollup-based production bundling.                                          |
| **Styling**            | Tailwind CSS                | 3.4.17       | Utility-first CSS framework providing responsive design and minimal final CSS footprint.                                   |
| **HTTP Client**        | Axios                       | 1.7.9        | Request/response interceptors facilitating automatic JWT token injection and centralized error handling.                   |
| **Icons**              | Lucide React                | 0.468.0      | Lightweight, consistent SVG icon set.                                                                                      |
| **Containerization**   | Docker                      | Multi-stage  | Reproducible multi-stage builds (`maven:3.9-eclipse-temurin-21` -> `eclipse-temurin:21-jre`).                              |

---

## Backend Architecture and Engineering Decisions

### 1. Layered Application Structure

The backend adheres to standard layered architecture patterns:

- **Controller Layer (`com.PriceIQ.PriceIQ.controller`):** Exposes REST endpoints, validates incoming DTOs using `@Valid`, and translates service responses into standardized HTTP entities.
- **Service Layer (`com.PriceIQ.PriceIQ.service.impl`):** Encapsulates core business rules, transactional boundaries, and Kafka event triggers.
- **Repository Layer (`com.PriceIQ.PriceIQ.repository`):** Extends `JpaRepository` and `JpaSpecificationExecutor` to execute relational queries and custom JPQL/native joins.
- **Entity Layer (`com.PriceIQ.PriceIQ.entity`):** Rich JPA domain models with Hibernate annotations and lifecycle timestamps (`@CreationTimestamp`, `@UpdateTimestamp`).
- **DTO Layer (`com.PriceIQ.PriceIQ.dto`):** Decouples internal database entities from external API contracts to prevent inadvertent data exposure.

### 2. Authentication and Token Lifecycle

Authentication is implemented via JSON Web Tokens (JWT) configured with HMAC-SHA256:

- **Access Token:** Short-lived token (default: 24 hours / 86,400,000 ms) passed via `Authorization: Bearer <token>` for stateless authentication.
- **Refresh Token:** Longer-lived token (default: 7 days / 604,800,000 ms) exchanged via `/api/v1/auth/refresh-token` to retrieve fresh credentials without re-entering passwords.
- **Principal Resolution:** The `UserContextHelper` component inspects the `SecurityContextHolder` at runtime to extract the active `userId` without duplicating repository lookups across controller methods.

```mermaid
sequenceDiagram
    autonumber
    actor Client
    participant AuthCtrl as AuthController
    participant AuthSvc as AuthServiceImpl
    participant UserRepo as UserRepository
    participant JwtSvc as JwtService

    Client->>AuthCtrl: POST /api/v1/auth/login (email, password)
    AuthCtrl->>AuthSvc: login(LoginRequest)
    AuthSvc->>AuthSvc: AuthenticationManager.authenticate()
    AuthSvc->>UserRepo: findByEmail(email)
    UserRepo-->>AuthSvc: User Entity
    AuthSvc->>JwtSvc: generateToken(UserDetails)
    JwtSvc-->>AuthSvc: Access Token
    AuthSvc->>JwtSvc: generateRefreshToken(UserDetails)
    JwtSvc-->>AuthSvc: Refresh Token
    AuthSvc-->>AuthCtrl: AuthResponse DTO
    AuthCtrl-->>Client: 200 OK (Tokens + User Profile)
```

### 3. Dynamic Query Execution via Specifications

To support flexible catalog searching without brittle method overloading, `ProductServiceImpl` employs Spring Data JPA `Specification<Product>`:

- Combines category, brand, and price-range predicates dynamically.
- Enforces purchasable constraints (`active = true` and `stockQuantity > 0`).
- Integrates seamlessly with database-level pagination (`PageRequest.of(page, size, sort)`).

### 4. Non-Blocking Event Isolation

Publishing user telemetry directly from HTTP request handlers introduces latency risks if the message broker experiences network degradation. PriceIQ addresses this by wrapping Kafka publishing inside try-catch handlers with asynchronous callbacks (`whenComplete`):

```java
kafkaTemplate.send(USER_EVENTS_TOPIC, String.valueOf(request.getUserId()), payload)
    .whenComplete((result, exception) -> {
        if (exception != null) {
            log.error("Kafka publish failed for event={}, product={}",
                      request.getEventType(), request.getProductId(), exception);
        } else {
            log.info("Kafka publish succeeded for event={}, product={}",
                     request.getEventType(), request.getProductId());
        }
    });
```

A failure in Kafka connectivity never aborts the primary database transaction or causes customer-facing API errors.

---

## Event-Driven Architecture

### Event Flow Pipeline

When a user browses or purchases items, the frontend or backend service emits an `EventRequest` payload.

```mermaid
sequenceDiagram
    autonumber
    actor User as User / Browser
    participant API as Spring Boot Service
    participant Producer as KafkaProducerService
    participant Kafka as Kafka Topic [user-events]
    participant RecGroup as RecommendationConsumer (recommendation-service)
    participant StatGroup as AnalyticsConsumer (analytics-service)
    participant ActGroup as ActivityConsumer (activity-db-service)
    participant DB as PostgreSQL

    User->>API: Add product to cart / View product
    API->>DB: Persist cart mutation / View event
    API->>Producer: publishUserEvent(EventRequest)
    Producer-->>Kafka: Send record (Key: userId)
    Note over Producer,Kafka: Non-blocking asynchronous dispatch

    par Consumer Group 1
        Kafka->>RecGroup: Event message
        RecGroup->>DB: Upsert UserProductFeature
        RecGroup->>RecGroup: Calculate Weighted Scores
        RecGroup->>DB: Replace top 20 UserRecommendations
    and Consumer Group 2
        Kafka->>StatGroup: Event message
        StatGroup->>DB: Increment viewCount / cartCount / purchaseCount
    and Consumer Group 3
        Kafka->>ActGroup: Event message
        ActGroup->>DB: Insert immutable record in user_events
    end
```

### Kafka Configuration Details

- **Topic:** `user-events`
- **Partitions:** 3 (configured via `NewTopic` bean in `KafkaConfig`)
- **Partition Key:** `userId` (guarantees that all events for a given user arrive in strict sequential order at the same partition)
- **Producer Guarantees:**
  - `enable.idempotence = true` (eliminates duplicate events at broker ingestion)
  - `acks = all` (ensures durability across all in-sync replicas)
  - `retries = 3`
- **Security & Network:**
  - Configured for SASL_SSL with SCRAM-SHA-256 (supports managed cloud providers like Aiven or self-hosted clusters).
  - Custom truststore verification using `aiven-ca.pem` certificate bundling.

---

## Recommendation System

PriceIQ avoids treating recommendations as a monolithic black box. The system combines three distinct algorithmic pipelines:

```mermaid
flowchart LR
    subgraph Inputs["Interaction Telemetry"]
        V["Product Views (W=1.0)"]
        W["Wishlist (W=2.0)"]
        C["Cart Additions (W=3.0)"]
        P["Purchases (W=10.0)"]
    end

    subgraph Scoring["Weighted Scoring Strategy"]
        BASE["Base Score Calculation"]
        REC["Recency Bonus<br/>• Today: +5<br/>• Week: +3<br/>• Month: +1"]
        POP["Normalized Popularity<br/>(trendScore / maxTrend) * 0.5"]
    end

    subgraph Output["Pre-computed Storage"]
        RANK["Sort Descending & Take Top 20"]
        RECS_TABLE[("user_recommendations Table")]
    end

    V --> BASE
    W --> BASE
    C --> BASE
    P --> BASE

    BASE --> SCORE["Total Score = Base + Recency + Popularity"]
    REC --> SCORE
    POP --> SCORE

    SCORE --> RANK
    RANK --> RECS_TABLE
```

### 1. Personalized User Feed (`/api/v1/recommendations/feed`)

- **Pipeline:** Pre-computed asynchronously by `RecommendationConsumer` upon receiving user interaction events.
- **Affinity Formula (`WeightedScoringStrategy`):**
  $$\text{Score} = (1.0 \times \text{views}) + (2.0 \times \text{wishlists}) + (3.0 \times \text{carts}) + (10.0 \times \text{purchases}) + \text{RecencyBonus} + (0.5 \times \text{NormalizedPopularity})$$
- **Recency Decay:**
  - Interaction within 24 hours: $+5.0$
  - Interaction within 7 days: $+3.0$
  - Interaction within 30 days: $+1.0$
  - Older than 30 days: $0.0$
- **Popularity Normalization:** In-memory cached maximum trend score (60-second JVM TTL) ensures global trends nudge cold products without dominating personalized intent.
- **Storage:** Results are written directly to `user_recommendations` (`user_id`, `product_id`, `score`, `rank`). Client feed queries execute an indexed `findByUserIdOrderByRankAsc` query in under 5ms without running live aggregations.
- **Cold-Start Strategy:** When an unknown user requests `/feed`, the system falls back seamlessly to `getTrendingProducts(20)`.

### 2. Content-Based Similar Products (`/api/v1/recommendations/similar/{productId}`)

Evaluates candidate products within the same category using a composite similarity score:

$$\text{SimilarityScore} = S_{\text{brand}} + S_{\text{price}} + S_{\text{attr}}$$

- **Brand Match Bonus ($S_{\text{brand}}$):** $+0.50$ if `candidate.brand.equalsIgnoreCase(source.brand)`.
- **Price Proximity ($S_{\text{price}}$):** Up to $+0.30$, calculated as:
  $$S_{\text{price}} = 0.30 \times \max\left(0, 1.0 - \frac{|P_{\text{source}} - P_{\text{candidate}}|}{P_{\text{source}}}\right)$$
- **Attribute Overlap ($S_{\text{attr}}$):** Up to $+0.20$ based on the Jaccard similarity coefficient of specification keys:
  $$S_{\text{attr}} = 0.20 \times \frac{|K_{\text{source}} \cap K_{\text{candidate}}|}{|K_{\text{source}} \cup K_{\text{candidate}}|}$$
- **Tie-Breaking:** Deterministic sort by `productId ASC`.
- **Integrity Filters:** Excludes the source product itself and strictly enforces `active = true` and `stockQuantity > 0`.

### 3. Frequently Bought Together (`/api/v1/recommendations/fbt/{productId}`)

- **Signal:** Direct co-occurrence analysis from the `order_items` table.
- **Query:** Identifies all other products that share an `order_id` with the target product, ordered by co-purchase frequency.
- **Fallback:** If fewer co-purchased items exist than the requested limit, the remaining slots are populated using top-selling items from the same category.

### 4. Global Trending (`/api/v1/recommendations/trending`)

- **Formula:**
  $$\text{TrendScore} = (1.0 \times \text{viewCount}) + (3.0 \times \text{cartCount}) + (10.0 \times \text{purchaseCount})$$
- **Performance:** Reads pre-aggregated counters from `product_statistics` rather than scanning raw interaction logs.

---

## Database Design

PriceIQ uses PostgreSQL with Hibernate ORM managing relational schemas.

```mermaid
erDiagram
    USERS ||--o{ CARTS : owns
    USERS ||--o{ ORDERS : places
    USERS ||--o{ WISHLISTS : saves
    USERS ||--o{ REVIEWS : writes
    USERS ||--o{ USER_EVENTS : triggers
    USERS ||--o{ USER_PRODUCT_FEATURES : develops
    USERS ||--o{ USER_RECOMMENDATIONS : receives

    PRODUCTS ||--o{ PRODUCT_IMAGES : contains
    PRODUCTS ||--o{ PRODUCT_ATTRIBUTES : defines
    PRODUCTS ||--o| PRODUCT_STATISTICS : tracks
    PRODUCTS ||--o{ CART_ITEMS : included_in
    PRODUCTS ||--o{ ORDER_ITEMS : ordered_as
    PRODUCTS ||--o{ WISHLISTS : bookmarked_in
    PRODUCTS ||--o{ REVIEWS : reviewed_by

    CARTS ||--o{ CART_ITEMS : holds
    ORDERS ||--o{ ORDER_ITEMS : contains
    ORDERS ||--|| PAYMENTS : settled_by

    USERS {
        bigint id PK
        varchar email UK
        varchar password
        varchar firstName
        varchar lastName
        varchar role
        boolean enabled
    }

    PRODUCTS {
        bigint id PK
        varchar sku UK
        varchar name
        numeric currentPrice
        numeric basePrice
        int stockQuantity
        boolean active
        varchar category
        varchar brand
        double averageRating
    }

    PRODUCT_STATISTICS {
        bigint productId PK
        bigint viewCount
        bigint cartCount
        bigint purchaseCount
    }

    ORDERS {
        bigint id PK
        varchar orderNumber UK
        bigint user_id FK
        numeric totalAmount
        varchar orderStatus
        varchar trackingNumber
    }

    PAYMENTS {
        bigint id PK
        bigint order_id FK,UK
        varchar transactionId UK
        varchar paymentMethod
        varchar paymentStatus
        numeric amount
    }

    USER_PRODUCT_FEATURES {
        bigint user_id PK,FK
        bigint product_id PK,FK
        int viewCount
        int cartCount
        int purchaseCount
        int wishlistCount
        timestamp lastInteraction
    }

    USER_RECOMMENDATIONS {
        bigint id PK
        bigint user_id FK
        bigint product_id FK
        double score
        int rank
    }
```

### Table Responsibilities

- `users`: Core authentication identity, role flags (`USER`, `ADMIN`), and contact information.
- `products`: Product master record (SKU, brand, category, active status, stock levels).
- `product_images`: 1-to-many product gallery with `primary_image` flag and display order.
- `product_attributes`: Key-value attribute specifications (e.g., storage capacity, color, material).
- `product_statistics`: Real-time aggregated engagement counters for trend calculations.
- `carts` & `cart_items`: Active user shopping basket tracking quantities and price snapshots.
- `orders` & `order_items`: Permanent snapshot of purchased items, addresses, tax, and order statuses.
- `payments`: Financial transaction records linking payment provider IDs to orders.
- `user_events`: Raw, immutable telemetry event stream.
- `user_product_features`: Composite-key table (`user_id`, `product_id`) maintaining per-pair interaction counts.
- `user_recommendations`: Materialized recommendation ranks for low-latency feed retrieval.

---

## API Documentation

All API routes are prefixed with `/api/v1` (with the exception of `/api/images/upload`).

### Endpoint Inventory

| Method   | Endpoint                               | Description                                           | Auth Required |
| :------- | :------------------------------------- | :---------------------------------------------------- | :------------ |
| `POST`   | `/api/v1/auth/register`                | Register new user account                             | Public        |
| `POST`   | `/api/v1/auth/login`                   | Authenticate user and issue JWT tokens                | Public        |
| `POST`   | `/api/v1/auth/refresh-token`           | Exchange refresh token for fresh access token         | Required      |
| `GET`    | `/api/v1/products`                     | Paginated product list with multi-parameter filtering | Public        |
| `GET`    | `/api/v1/products/{productId}`         | Retrieve single product details by ID                 | Public        |
| `GET`    | `/api/v1/products/search`              | Full-text product search by keyword                   | Public        |
| `POST`   | `/api/v1/products`                     | Create new catalog product                            | Required      |
| `PUT`    | `/api/v1/products/{productId}`         | Update existing product details                       | Required      |
| `DELETE` | `/api/v1/products/{productId}`         | Delete product from catalog                           | Required      |
| `GET`    | `/api/v1/recommendations/feed`         | Personalized product feed for active user             | Required      |
| `GET`    | `/api/v1/recommendations/similar/{id}` | Content-based similar products                        | Public        |
| `GET`    | `/api/v1/recommendations/fbt/{id}`     | Frequently bought together products                   | Public        |
| `GET`    | `/api/v1/recommendations/trending`     | Global trending product ranking                       | Public        |
| `GET`    | `/api/v1/cart/{userId}`                | Retrieve current active shopping cart                 | Required      |
| `POST`   | `/api/v1/cart/add`                     | Add product to shopping cart                          | Required      |
| `PUT`    | `/api/v1/cart/update-quantity/{id}`    | Update cart item quantity                             | Required      |
| `DELETE` | `/api/v1/cart/remove/{id}`             | Remove line item from cart                            | Required      |
| `DELETE` | `/api/v1/cart/clear/{userId}`          | Empty all items from active cart                      | Required      |
| `GET`    | `/api/v1/wishlist/{userId}`            | Retrieve user wishlist items                          | Required      |
| `POST`   | `/api/v1/wishlist/add`                 | Add product to wishlist                               | Required      |
| `DELETE` | `/api/v1/wishlist/remove/{id}`         | Remove product from wishlist                          | Required      |
| `POST`   | `/api/v1/orders`                       | Place order from items                                | Required      |
| `GET`    | `/api/v1/orders/{orderId}`             | Get order details by order ID                         | Required      |
| `GET`    | `/api/v1/orders/user/{userId}`         | Get historical orders for a user                      | Required      |
| `POST`   | `/api/v1/payments`                     | Process and record payment                            | Required      |
| `GET`    | `/api/v1/payments/{paymentId}`         | Retrieve payment status and gateway details           | Required      |
| `POST`   | `/api/v1/reviews`                      | Submit product review and rating                      | Required      |
| `GET`    | `/api/v1/reviews/product/{id}`         | List reviews for a specific product                   | Public        |
| `POST`   | `/api/v1/events`                       | Submit client-side telemetry event                    | Required      |
| `GET`    | `/api/v1/analytics/dashboard`          | Administrative analytics overview                     | Required      |
| `GET`    | `/api/v1/analytics/trending-products`  | Product view count rankings                           | Required      |
| `GET`    | `/api/v1/analytics/conversion-rate`    | Calculated conversion metrics                         | Required      |
| `POST`   | `/api/images/upload`                   | Upload image file to local media store                | Required      |

---

### Request / Response Examples

#### 1. User Registration

```bash
curl -X POST http://localhost:8081/api/v1/auth/register \
  -H "Content-Type: application/json" \
  -d '{
    "firstName": "zhsraD",
    "lastName": "_Prog",
    "email": "zhsraD@example.com",
    "password": "SecurePassword123",
    "phoneNumber": "+919999999999"
  }'
```

```json
{
  "userId": 1,
  "firstName": "zhsraD",
  "lastName": "_Prog",
  "email": "zhsraD@example.com",
  "role": "USER",
  "accessToken": "eyJhbGciOiJIUzI1NiJ9...",
  "refreshToken": "eyJhbGciOiJIUzI1NiJ9..."
}
```

#### 2. Paginated Product Query with Filters

```bash
curl -X GET "http://localhost:8081/api/v1/products?category=Electronics&minPrice=10000&maxPrice=90000&page=0&size=5&sortBy=currentPrice"
```

```json
{
  "content": [
    {
      "id": 14,
      "name": "Galaxy S24",
      "description": "Flagship smartphone with AI camera",
      "sku": "SAM-S24-128",
      "brand": "Samsung",
      "category": "Electronics",
      "basePrice": 84999.0,
      "currentPrice": 79999.0,
      "stockQuantity": 25,
      "averageRating": 4.8,
      "totalReviews": 12,
      "active": true,
      "images": [
        {
          "id": 3,
          "imageUrl": "/uploads/products/galaxy-s24.png",
          "primaryImage": true,
          "displayOrder": 1,
          "altText": "Front view"
        }
      ],
      "attributes": {
        "color": "Onyx Black",
        "storage": "256GB"
      }
    }
  ],
  "pageable": {
    "pageNumber": 0,
    "pageSize": 5,
    "offset": 0
  },
  "totalElements": 1,
  "totalPages": 1,
  "last": true
}
```

#### 3. Fetching Content-Based Similar Products

```bash
curl -X GET "http://localhost:8081/api/v1/recommendations/similar/14?limit=4"
```

```json
[
  {
    "id": 15,
    "name": "Galaxy S24 Ultra",
    "brand": "Samsung",
    "category": "Electronics",
    "currentPrice": 124999.0,
    "stockQuantity": 10,
    "averageRating": 4.9,
    "active": true
  }
]
```

#### 4. Emitting User Interaction Telemetry

```bash
curl -X POST http://localhost:8081/api/v1/events \
  -H "Authorization: Bearer <TOKEN>" \
  -H "Content-Type: application/json" \
  -d '{
    "userId": 1,
    "productId": 14,
    "eventType": "PRODUCT_VIEW",
    "sessionId": "sess-9a8b7c6d",
    "metadata": "source=similar_carousel"
  }'
```

```json
{
  "success": true,
  "message": "Event tracked successfully"
}
```

---

## Project Structure

```
PriceIQ/
├── .github/                      # CI/CD and repository workflows
├── priceiq-backend/              # Spring Boot 3 Java application
│   ├── src/
│   │   ├── main/
│   │   │   ├── java/com/PriceIQ/PriceIQ/
│   │   │   │   ├── config/       # Security, Kafka, CORS, JWT configurations
│   │   │   │   ├── controller/   # REST controllers for API resources
│   │   │   │   ├── dto/          # Request and response data transfer objects
│   │   │   │   ├── entity/       # JPA entities and Hibernate models
│   │   │   │   ├── exception/    # Custom exceptions & GlobalExceptionHandler
│   │   │   │   ├── repository/   # Spring Data JPA repositories
│   │   │   │   ├── security/     # CustomUserDetailsService & entry points
│   │   │   │   ├── service/      # Service interfaces & Kafka consumer implementations
│   │   │   │   │   └── impl/     # Recommendation, product, order, event implementations
│   │   │   │   ├── specification/# JPA dynamic filtering specifications
│   │   │   │   └── util/         # User context resolution helpers
│   │   │   └── resources/
│   │   │       ├── application.yaml  # Spring configuration profile
│   │   │       └── aiven-ca.pem      # SSL Certificate for Kafka broker auth
│   │   └── test/java/com/PriceIQ/PriceIQ/
│   │       ├── controller/       # Mockito unit tests for controllers
│   │       └── service/          # Unit tests for scoring & recommendation services
│   ├── Dockerfile                # Multi-stage container build configuration
│   ├── pom.xml                   # Maven dependencies and build plugins
│   └── api_contract.md           # OpenAPI 3.1 schema specification
├── priceiq-frontend/             # React 18 single page application
│   ├── src/
│   │   ├── api/                  # Axios HTTP client and centralized API routes
│   │   ├── components/           # Reusable UI primitives and layout wrappers
│   │   ├── context/              # Authentication and session state providers
│   │   ├── pages/                # Store, Catalog, Account, and Admin view pages
│   │   ├── main.jsx              # Application entry point and router declarations
│   │   └── styles.css            # Tailwind directives and custom layout styles
│   ├── package.json              # NPM script definitions and dependencies
│   ├── vite.config.js            # Vite bundler build settings
│   └── tailwind.config.js        # Tailwind CSS utility definitions
└── README.md                     # Technical documentation and architecture guide
```

---

## Installation and Local Setup

### Prerequisites

- **Java Development Kit (JDK):** Version 21 or newer
- **Maven:** Version 3.8+ (or use system maven)
- **Node.js & npm:** Node.js v18+ and npm v9+
- **PostgreSQL:** Local PostgreSQL instance or a serverless instance (e.g., Neon)
- **Apache Kafka:** Local Kafka cluster or a managed cloud cluster (e.g., Aiven)

---

### Step 1: Clone the Repository

```bash
git clone https://github.com/Darshz-Prog/PriceIQ.git
cd PriceIQ
```

---

### Step 2: Configure Environment Variables

Create `.env` configuration files in both `priceiq-backend` and `priceiq-frontend`.

#### Backend Configuration (`priceiq-backend/.env`)

```ini
# Server Port
SERVER_PORT=8081

# PostgreSQL Connection
SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/priceiq
DB_USERNAME=postgres
DB_PASSWORD=your_postgres_password

# JWT Security
JWT_SECRET=your_base64_or_hex_encoded_secret_key_minimum_256_bits_length
JWT_EXPIRATION=86400000

# Kafka Configuration
KAFKA_BOOTSTRAP_SERVERS=localhost:9092
KAFKA_SECURITY_PROTOCOL=PLAINTEXT
KAFKA_SASL_MECHANISM=PLAIN
KAFKA_USERNAME=
KAFKA_PASSWORD=

# Optional OAuth2 (Google)
GOOGLE_CLIENT_ID=optional_client_id
GOOGLE_CLIENT_SECRET=optional_client_secret
```

> **Note on Managed Kafka (e.g., Aiven):**
> If connecting to a cloud-managed Kafka cluster using SASL_SSL:
>
> - Set `KAFKA_SECURITY_PROTOCOL=SASL_SSL`
> - Set `KAFKA_SASL_MECHANISM=SCRAM-SHA-256`
> - Ensure `priceiq-backend/src/main/resources/aiven-ca.pem` contains the root CA certificate.

#### Frontend Configuration (`priceiq-frontend/.env`)

```ini
# Backend API Base URL
VITE_API_BASE_URL=http://localhost:8081
```

---

### Step 3: Start the Backend Service

```bash
cd priceiq-backend
mvn clean spring-boot:run
```

The Spring Boot backend will start on port `8081`. Hibernate will automatically initialize and update the database schema based on the entities.

Swagger documentation and OpenAPI specifications will be available at:
`http://localhost:8081/swagger-ui/index.html`

---

### Step 4: Start the Frontend Application

Open a separate terminal window:

```bash
cd priceiq-frontend
npm install
npm run dev
```

The Vite development server will start at:
`http://localhost:5173`

---

## Environment Variables

| Variable                  | Scope    | Description                                    | Default / Example                          | Required        |
| :------------------------ | :------- | :--------------------------------------------- | :----------------------------------------- | :-------------- |
| `SERVER_PORT`             | Backend  | HTTP port for the Spring Boot server           | `8081`                                     | Optional        |
| `SPRING_DATASOURCE_URL`   | Backend  | JDBC connection URL for PostgreSQL             | `jdbc:postgresql://localhost:5432/priceiq` | **Required**    |
| `DB_USERNAME`             | Backend  | PostgreSQL database user                       | `postgres`                                 | **Required**    |
| `DB_PASSWORD`             | Backend  | PostgreSQL database user password              | `postgres`                                 | **Required**    |
| `JWT_SECRET`              | Backend  | Secret key used to sign HMAC-SHA256 JWTs       | Secure random string (min 32 chars)        | **Required**    |
| `JWT_EXPIRATION`          | Backend  | Access token validity duration in milliseconds | `86400000` (24h)                           | Optional        |
| `KAFKA_BOOTSTRAP_SERVERS` | Backend  | Host and port list for the Kafka cluster       | `localhost:9092`                           | **Required**    |
| `KAFKA_SECURITY_PROTOCOL` | Backend  | Security protocol for Kafka communication      | `SASL_SSL` or `PLAINTEXT`                  | **Required**    |
| `KAFKA_SASL_MECHANISM`    | Backend  | SASL mechanism for Kafka authentication        | `SCRAM-SHA-256`                            | If SASL enabled |
| `KAFKA_USERNAME`          | Backend  | SASL username for Kafka                        | `user`                                     | If SASL enabled |
| `KAFKA_PASSWORD`          | Backend  | SASL password for Kafka                        | `secret`                                   | If SASL enabled |
| `GOOGLE_CLIENT_ID`        | Backend  | OAuth2 Client ID for Google login              | `your-id.apps.googleusercontent.com`       | Optional        |
| `GOOGLE_CLIENT_SECRET`    | Backend  | OAuth2 Client Secret for Google login          | `your-secret`                              | Optional        |
| `VITE_API_BASE_URL`       | Frontend | Base URL pointing to the Spring Boot API       | `http://localhost:8081`                    | **Required**    |

---

## Usage Guide

### 1. Registering an Account

Navigate to `http://localhost:5173/register` or execute the `/api/v1/auth/register` curl command. Enter your first name, last name, email address, and a password. Upon registration, you are issued a JWT access token automatically stored in `localStorage`.

### 2. Exploring the Catalog

Visit the home route `/` to browse products. Use the sidebar filters to narrow products by category (e.g., `Electronics`, `Clothing`), brand, and price brackets. The search bar dynamically calls `/api/v1/products/search?keyword=...`.

### 3. Viewing Recommendations

- **Personalized Feed:** Once logged in, navigate to `/recommendations` to see products ranked specifically for your interaction profile.
- **Product Page Carousels:** On any product details page (`/products/:id`), two distinct recommendation sections render below the main product details:
  - **Frequently Bought Together:** Recommends items commonly purchased in the same transaction.
  - **Similar Products:** Shows items within the same category ranked by brand alignment, price similarity, and specification matches.

### 4. Cart and Checkout

Click **Add to Cart** on any product. Open `/cart` to adjust quantities or remove items. Proceed to `/checkout` to simulate order placement and payment execution.

---

## Testing

PriceIQ emphasizes unit testing for core business logic, recommendation scoring rules, and controller request validation.

### Implemented Test Suites

- `RecommendationServiceTest`: Tests personalized feed generation, empty-history trending fallback, content-based brand/price scoring, and co-purchase basket analysis.
- `WeightedScoringStrategyTest`: Validates that interaction weighting, logarithmic recency bonuses, and normalized popularity compute the expected composite affinity score.
- `RecommendationControllerTest`: Verifies parameter clamping (e.g., bounding user limits to safe intervals) and authenticated user context resolution.
- `ProductControllerTest`: Ensures response mapping preserves active status flags and price representations.
- `CartServiceTest` & `ProductServiceTest`: Tests transactional cart updates and catalog pagination logic.

### Executing Tests

To run the unit test suite:

```bash
cd priceiq-backend
mvn test
```

### Testing Assessment and Upcoming Coverage

- **Current State:** 19 isolated Mockito unit tests covering core recommendation and catalog logic.
- **Identified Gap:** End-to-end integration tests (such as full context boot in `PriceIqApplicationTests`) currently require mocked broker beans or local containerized Kafka/Postgres instances.
- **Planned Work:** Implementing Testcontainers for PostgreSQL and Kafka to enable full integration test coverage in CI pipelines.

---

## Performance and Scalability

### Implemented Architectural Optimizations

- **Pre-Computed Materialized Feeds:** The `/api/v1/recommendations/feed` endpoint never performs live joins across historical logs. Recommendations are written in advance by Kafka consumers to `user_recommendations`, turning feed retrieval into a fast index read.
- **Database Indexing & Specifications:** Queries leverage indexed foreign keys on `user_id` and `product_id`, combined with database-level `LIMIT`/`OFFSET` pagination to avoid memory bloat.
- **Kafka Partition Key Affinity:** Publishing events partitioned by `userId` guarantees sequential processing per user while allowing independent partitions to be processed concurrently across consumer threads.
- **In-Memory Cache TTL:** `WeightedScoringStrategy` caches the global `maxTrendScore` in memory for 60 seconds, preventing frequent table scans of `product_statistics` during scoring operations.

### Scalability Considerations & Planned Enhancements

- **Redis Distributed Caching:** Transitioning in-memory JVM caches to a distributed Redis cluster for sub-millisecond retrieval of product details and hot trending rankings.
- **Database Read Replicas:** Routing high-volume product search queries to PostgreSQL read replicas while directing cart and order mutations to the primary instance.
- **Batch Processing:** Grouping user feature upserts into bulk database writes during periods of intense telemetry traffic.
- **Still need to Improve:** Still there are some bugs and performance issues that need to be addressed and resolved will do as the project goes on.

---

## Security

### Implemented Security Controls

- **Stateless Authentication:** Spring Security configured with `SessionCreationPolicy.NEVER`, removing server-side session state risks.
- **HMAC-SHA256 Signed Tokens:** JWT signatures verified on every non-public request using `JwtFilter` extending `OncePerRequestFilter`.
- **Password Hashing:** Passwords encoded using Spring Security's `BCryptPasswordEncoder` prior to persistence.
- **Cross-Origin Resource Sharing (CORS):** Explicit `CorsConfig` permitting frontend origins while securing internal actuator and management endpoints.
- **SQL Injection Prevention:** All database operations utilize parameterized queries through Spring Data JPA / Hibernate specifications.

### Security Limitations and In-Progress Hardening

- **Contract/Security Consistency:** The OpenAPI documentation declares global Bearer tokens across all endpoints; public authentication and discovery routes are permitted via explicit matchers in `SecurityConfig`.
- **Secret Management:** Secrets are injected via environment variables; integration with production secret managers (e.g., AWS Secrets Manager, HashiCorp Vault) is planned.
- **Role-Based Access Control (RBAC):** Admin endpoints are protected by `@PreAuthorize("hasRole('ADMIN')")`, but public sign-up defaults all users to `Role.USER`.

---

## Roadmap and Development Progress

### Completed

- [x] Spring Boot 3 + Java 21 core application setup.
- [x] PostgreSQL relational schema with Hibernate JPA entities.
- [x] Stateless JWT authentication and refresh token exchange.
- [x] Product catalog with multi-field JPA Specification filtering and pagination.
- [x] Full shopping cart, wishlist, and multi-item order management lifecycle.
- [x] Kafka producer telemetry pipeline with asynchronous non-blocking callbacks.
- [x] Multi-consumer architecture (`recommendation-service`, `analytics-service`, `activity-db-service`).
- [x] Multi-signal recommendation engine:
  - [x] Asynchronously pre-computed personalized user feeds.
  - [x] Content-based similar products (brand + price + attribute Jaccard).
  - [x] Frequently bought together basket analysis.
  - [x] Trending products via weighted engagement counters.
- [x] React 18 single page application with catalog browsing, carousels, and account views.
- [x] OpenAPI 3.1 contract generation and interactive Swagger UI.

### Currently In Progress

- [ ] Dynamic pricing engine completion (`PricingAlgorithmServiceImpl` and `PriceController`).
- [ ] Administrative analytics dashboard and role management (`AdminController`).
- [ ] Flyway database migration scripts replacing `ddl-auto: update`.
- [ ] Redis distributed cache layer activation (`RedisConfig` and `RedisCacheServiceImpl`).

### Pending Implementation

- [ ] Real-world payment gateway integration (Stripe / Razorpay webhooks).
- [ ] Testcontainers integration for automated Kafka/PostgreSQL CI testing.
- [ ] Docker Compose orchestration for full local multi-container development.
- [ ] Dedicated ML inference client (`MlServiceClient`) connecting to external Python recommendation models.

### Future Enhancements

- [ ] Graph-based collaborative filtering (e.g., Neo4j or vector embeddings).
- [ ] Kafka Dead-Letter Queues (DLQ) for resilient handling of unprocessable telemetry.
- [ ] Distributed tracing using OpenTelemetry and Prometheus/Grafana monitoring.

---

## Future Improvements and Engineering Ideas

1. **Vector Embeddings for Semantic Product Similarity:**
   Replace the current Jaccard attribute matching with text vector embeddings (e.g., utilizing `pgvector` in PostgreSQL) to calculate cosine similarity across rich product descriptions.
2. **Dead Letter Queue (DLQ) & Circuit Breaking:**
   Implement a Kafka Dead Letter Queue for the `RecommendationConsumer` to quarantine malformed telemetry events without halting partition offset progression.
3. **Event Schema Evolution with Avro & Schema Registry:**
   Transition the current JSON payload serialization to Apache Avro and Confluent Schema Registry to ensure backward-compatible event evolution across microservices.
4. **Distributed Cache Invalidation:**
   Implement cache-aside and write-through caching in Redis with automated pub/sub invalidation when product inventories update.

---

## Contributing and Collaboration

PriceIQ is an evolving engineering project. Developers, students, backend engineers, and system design enthusiasts are encouraged to contribute.

Whether your interest lies in optimizing database queries, experimenting with recommendation mathematics, refining Kafka consumer concurrency, or improving the frontend interface, contributions are welcome.

### How to Contribute

1. **Fork the Repository:** Create a personal fork on GitHub.
2. **Create a Feature Branch:**
   ```bash
   git checkout -b feature/your-feature-name
   ```
3. **Commit Your Work:** Write focused, atomic commits with clear messages:
   ```bash
   git commit -m "feat(recommendations): add exponential decay to interaction scoring"
   ```
4. **Maintain Test Integrity:** Ensure existing unit tests pass and add new tests covering your changes:
   ```bash
   mvn test
   ```
5. **Open a Pull Request:** Submit your pull request against the `main` branch, detailing:
   - The technical problem being addressed.
   - The architectural or algorithmic choices made.
   - Testing steps performed.

### Feedback and Feature Proposals

Have an idea to improve PriceIQ?

- Propose new recommendation algorithms or system design optimizations.
- Report bugs or configuration issues.
- Discuss architectural refinements.

Feel free to open an issue or start a discussion under [GitHub Issues](https://github.com/Darshz-Prog/PriceIQ/issues). Proposals are evaluated on technical merit, system consistency, and architectural feasibility.

---

## License

Just use and give feedback to me!!
