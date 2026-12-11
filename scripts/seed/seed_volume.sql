-- PriceIQ: deterministic, coherent benchmark dataset v2
-- 1,000 users | 100,000 products | 10,000 orders
-- 20,000 order items | 1,000,000 events | 20,000 recommendations
-- 15 categories | 45 brands | 60 product types

\timing on

BEGIN;

-- ============================================================
-- 0. CATEGORY / BRAND / PRODUCT-TYPE MAPPING
-- 15 categories x 3 brands x 4 product types = 45 / 60
-- ============================================================

CREATE TEMP TABLE seed_catalogue (
    cat_idx INTEGER PRIMARY KEY,
    category TEXT NOT NULL,
    brands TEXT[] NOT NULL,
    product_types TEXT[] NOT NULL
) ON COMMIT DROP;

INSERT INTO seed_catalogue VALUES
(1, 'Electronics',
 ARRAY['Samsung','Apple','Sony'],
 ARRAY['Smartphones','Tablets','Televisions','Headphones']),

(2, 'Fashion',
 ARRAY['Nike','Adidas','Puma'],
 ARRAY['Sneakers','T-Shirts','Jackets','Backpacks']),

(3, 'Home',
 ARRAY['Bosch','Philips','Whirlpool'],
 ARRAY['Vacuum Cleaners','Blenders','Air Purifiers','Washing Machines']),

(4, 'Books',
 ARRAY['Penguin','HarperCollins','Hachette'],
 ARRAY['Fiction','Nonfiction','Textbooks','Comics']),

(5, 'Sports',
 ARRAY['Decathlon','Yonex','Wilson'],
 ARRAY['Tennis Rackets','Footballs','Dumbbells','Yoga Mats']),

(6, 'Beauty',
 ARRAY['LOreal','Maybelline','Lakme'],
 ARRAY['Skincare','Foundation','Shampoo','Perfume']),

(7, 'Toys',
 ARRAY['Lego','Mattel','Hasbro'],
 ARRAY['Building Sets','Action Figures','Board Games','Dolls']),

(8, 'Automotive',
 ARRAY['Bosch','Michelin','Castrol'],
 ARRAY['Tyres','Engine Oil','Car Batteries','Dash Cameras']),

(9, 'Grocery',
 ARRAY['Nestle','Amul','Britannia'],
 ARRAY['Coffee','Dairy Products','Snacks','Breakfast Cereals']),

(10, 'Health',
 ARRAY['Omron','Dr Trust','Himalaya'],
 ARRAY['BP Monitors','Thermometers','Health Devices','Personal Care']),

(11, 'Pet Supplies',
 ARRAY['Pedigree','Royal Canin','Whiskas'],
 ARRAY['Dog Food','Cat Food','Pet Toys','Pet Grooming']),

(12, 'Office Supplies',
 ARRAY['HP','Canon','Epson'],
 ARRAY['Printers','Ink Cartridges','Paper','Office Equipment']),

(13, 'Gaming',
 ARRAY['Logitech','Razer','Corsair'],
 ARRAY['Gaming Mice','Gaming Keyboards','Gaming Headsets','Controllers']),

(14, 'Furniture',
 ARRAY['IKEA','Godrej','Nilkamal'],
 ARRAY['Office Chairs','Desks','Beds','Storage Cabinets']),

(15, 'Kitchen',
 ARRAY['Tefal','Prestige','Hawkins'],
 ARRAY['Cookware','Pressure Cookers','Air Fryers','Dinner Sets']);


-- ============================================================
-- 1. USERS
-- ============================================================

INSERT INTO users (
    account_non_locked, created_at, email, enabled,
    first_name, last_name, password, phone_number,
    role, updated_at
)
SELECT
    TRUE,
    NOW() - ((g % 90) || ' days')::interval,
    'loaduser_' || g || '@priceiq.test',
    TRUE,
    'Load',
    'User' || g,
    '$2a$10$h3yOt8vk6PKLVF2WjoiDkecNGrXRTBBXas0HHAEvRluu0fBn1OsPS',
    NULL,
    'USER',
    NOW()
FROM generate_series(1, 1000) AS g
ON CONFLICT (email) DO NOTHING;


-- Store actual IDs instead of assuming IDs are contiguous.

CREATE TEMP TABLE seed_users ON COMMIT DROP AS
SELECT
    id,
    ROW_NUMBER() OVER (ORDER BY email)::BIGINT AS user_rn
FROM users
WHERE email LIKE 'loaduser\_%@priceiq.test' ESCAPE '\';

CREATE UNIQUE INDEX ON seed_users(user_rn);
CREATE UNIQUE INDEX ON seed_users(id);


-- ============================================================
-- 2. PRODUCTS
-- Valid category -> brand -> product type combinations.
-- Each category gets approximately 6,667 products.
-- ============================================================

INSERT INTO products (
    active, average_rating, base_price, brand, category,
    created_at, current_price, description, name, sku,
    stock_quantity, total_reviews, updated_at
)
SELECT
    (g % 33 <> 0),

    ROUND((3.0 + ((g % 21) * 0.1))::numeric, 1)::double precision,

    ROUND((499 + ((g * 73) % 95000))::numeric, 2),

    c.brands[1 + (((g - 1) / 15) % 3)::int],

    c.category,

    NOW() - ((g % 365) || ' days')::interval,

    ROUND(
        ((499 + ((g * 73) % 95000))
        * (0.80 + ((g % 20) * 0.01)))::numeric,
        2
    ),

    'Benchmark product: '
        || c.brands[1 + (((g - 1) / 15) % 3)::int]
        || ' '
        || c.product_types[1 + (((g - 1) / 45) % 4)::int]
        || ' in '
        || c.category
        || ', SKU '
        || g,

    c.brands[1 + (((g - 1) / 15) % 3)::int]
        || ' '
        || c.product_types[1 + (((g - 1) / 45) % 4)::int]
        || ' '
        || CASE
            WHEN g % 4 = 0 THEN 'Pro'
            WHEN g % 4 = 1 THEN 'Plus'
            WHEN g % 4 = 2 THEN 'Classic'
            ELSE 'Essential'
        END
        || ' #'
        || g,

    'SKU-SEED-' || LPAD(g::text, 6, '0'),

    CASE
        WHEN g % 20 = 0 THEN 0
        ELSE 500 + (g % 500)
    END,

    g % 250,

    NOW()

FROM generate_series(1, 100000) AS g
JOIN seed_catalogue c
    ON c.cat_idx = ((g - 1) % 15) + 1

ON CONFLICT (sku) DO UPDATE SET
    active = EXCLUDED.active,
    average_rating = EXCLUDED.average_rating,
    base_price = EXCLUDED.base_price,
    brand = EXCLUDED.brand,
    category = EXCLUDED.category,
    created_at = EXCLUDED.created_at,
    current_price = EXCLUDED.current_price,
    description = EXCLUDED.description,
    name = EXCLUDED.name,
    stock_quantity = EXCLUDED.stock_quantity,
    total_reviews = EXCLUDED.total_reviews,
    updated_at = EXCLUDED.updated_at;


-- Build a stable product lookup.
-- No MIN(id) + COUNT(id) assumptions.
-- Each product gets a stable rank inside its category/brand group.

CREATE TEMP TABLE seed_product_pool ON COMMIT DROP AS
SELECT
    id,
    sku,
    name,
    category,
    brand,
    current_price,
    active,
    stock_quantity,

    ROW_NUMBER() OVER (
        PARTITION BY category, brand
        ORDER BY sku
    )::BIGINT AS product_rn,

    COUNT(*) OVER (
        PARTITION BY category, brand
    )::BIGINT AS pool_size

FROM products
WHERE sku LIKE 'SKU-SEED-%';

CREATE UNIQUE INDEX ON seed_product_pool(category, brand, product_rn);
CREATE UNIQUE INDEX ON seed_product_pool(id);
ANALYZE seed_product_pool;

CREATE TEMP TABLE seed_pool_sizes ON COMMIT DROP AS
SELECT
    category,
    brand,
    COUNT(*)::BIGINT AS pool_size
FROM seed_product_pool
GROUP BY category, brand;

CREATE UNIQUE INDEX ON seed_pool_sizes(category, brand);
ANALYZE seed_pool_sizes;


-- ============================================================
-- 3. USER PREFERENCES AND JOURNEYS
--
-- Each user gets:
--   1 preferred category
--   1 preferred brand
--   10 sessions / journeys
--
-- 1,000 users x 10 journeys = 10,000 journeys.
-- ============================================================

CREATE TEMP TABLE seed_journeys ON COMMIT DROP AS
SELECT
    j.journey_no::BIGINT AS journey_no,
    u.id AS user_id,
    u.user_rn,
    c.category,
    c.brands[1 + (((u.user_rn - 1) / 15) % 3)::int] AS brand,
    ps.pool_size

FROM generate_series(1, 10000) AS j(journey_no)

JOIN seed_users u
    ON u.user_rn = ((j.journey_no - 1) / 10) + 1

JOIN seed_catalogue c
    ON c.cat_idx = ((u.user_rn - 1) % 15) + 1

JOIN seed_pool_sizes ps
    ON ps.category = c.category
   AND ps.brand = c.brands[1 + (((u.user_rn - 1) / 15) % 3)::int];

CREATE UNIQUE INDEX ON seed_journeys(journey_no);
CREATE INDEX ON seed_journeys(user_id);


-- ============================================================
-- 4. PRECOMPUTE THE TWO PRODUCTS IN EACH JOURNEY'S CART
--
-- Cart product 1 = deterministic pool position based on 87.
-- Cart product 2 = deterministic pool position based on 88.
-- The same two products are used in the order and events.
-- ============================================================

CREATE TEMP TABLE seed_order_products ON COMMIT DROP AS
SELECT
    j.journey_no,
    j.user_id,

    p1.id AS product_1_id,
    p1.name AS product_1_name,
    p1.current_price AS price_1,

    p2.id AS product_2_id,
    p2.name AS product_2_name,
    p2.current_price AS price_2

FROM seed_journeys j

JOIN seed_product_pool p1
    ON p1.category = j.category
   AND p1.brand = j.brand
   AND p1.product_rn =
       ((j.journey_no * 37 + 87 * 17) % j.pool_size) + 1

JOIN seed_product_pool p2
    ON p2.category = j.category
   AND p2.brand = j.brand
   AND p2.product_rn =
       ((j.journey_no * 37 + 88 * 17) % j.pool_size) + 1;

CREATE UNIQUE INDEX ON seed_order_products(journey_no);


-- ============================================================
-- 5. ORDERS
-- One order per journey = 10,000 orders.
-- Subtotal = sum of two actual order items.
-- Tax = 5%; shipping = 49.
-- ============================================================

INSERT INTO orders (
    city, country, created_at, discount_amount,
    order_number, order_status, postal_code,
    shipping_address, shipping_charge, state,
    subtotal, tax_amount, total_amount,
    tracking_number, updated_at, user_id
)
SELECT
    'Bengaluru',
    'India',

    NOW() - ((j.journey_no % 180) || ' days')::interval
        + INTERVAL '100 minutes',

    0.00,

    'ORD-SEED-' || LPAD(j.journey_no::text, 6, '0'),

    'DELIVERED',
    '560001',
    j.journey_no || ' Seed Benchmark Ave',
    49.00,
    'KA',

    ROUND((j.price_1 + j.price_2)::numeric, 2),

    ROUND(((j.price_1 + j.price_2) * 0.05)::numeric, 2),

    ROUND(
        ((j.price_1 + j.price_2)
        + ((j.price_1 + j.price_2) * 0.05)
        + 49)::numeric,
        2
    ),

    'TRK-SEED-' || j.journey_no,
    NOW(),
    j.user_id

FROM seed_order_products j

ON CONFLICT (order_number) DO UPDATE SET
    city = EXCLUDED.city,
    country = EXCLUDED.country,
    created_at = EXCLUDED.created_at,
    discount_amount = EXCLUDED.discount_amount,
    order_status = EXCLUDED.order_status,
    postal_code = EXCLUDED.postal_code,
    shipping_address = EXCLUDED.shipping_address,
    shipping_charge = EXCLUDED.shipping_charge,
    state = EXCLUDED.state,
    subtotal = EXCLUDED.subtotal,
    tax_amount = EXCLUDED.tax_amount,
    total_amount = EXCLUDED.total_amount,
    tracking_number = EXCLUDED.tracking_number,
    updated_at = EXCLUDED.updated_at,
    user_id = EXCLUDED.user_id;


-- Rebuild only the order items belonging to our seed orders.
-- This corrects items from the previous seed script.

DELETE FROM order_items oi
USING orders o
WHERE oi.order_id = o.id
  AND o.order_number LIKE 'ORD-SEED-%';


INSERT INTO order_items (
    price_per_unit, product_name, quantity,
    total_price, order_id, product_id
)
SELECT
    j.price,
    j.product_name,
    1,
    j.price,
    o.id,
    j.product_id

FROM seed_order_products sop

JOIN orders o
    ON o.order_number =
       'ORD-SEED-' || LPAD(sop.journey_no::text, 6, '0')

CROSS JOIN LATERAL (
    VALUES
        (sop.product_1_id, sop.product_1_name, sop.price_1),
        (sop.product_2_id, sop.product_2_name, sop.price_2)
) AS j(product_id, product_name, price);


-- ============================================================
-- 6. USER EVENTS
--
-- 10,000 journeys x 100 events = 1,000,000 events.
--
-- Per journey:
--   1 search
--  70 product views
--  15 product clicks
--   8 cart additions
--   5 wishlist additions
--   1 purchase
--
-- Cart events and purchase event reference the same products
-- used in that journey's order.
-- ============================================================

-- Remove only events created by the previous seed versions.
-- This preserves non-seed application/user events.

DELETE FROM user_events
WHERE metadata::text LIKE 'seed=step0%'
   OR metadata::text LIKE 'seed=priceiq-v2%';


INSERT INTO user_events (
    created_at, event_type, metadata,
    search_keyword, session_id, product_id, user_id
)
SELECT
    NOW()
        - ((j.journey_no % 180) || ' days')::interval
        + (e.event_no || ' minutes')::interval,

    CASE
        WHEN e.event_no = 1 THEN 'SEARCH'
        WHEN e.event_no BETWEEN 2 AND 71 THEN 'PRODUCT_VIEW'
        WHEN e.event_no BETWEEN 72 AND 86 THEN 'PRODUCT_CLICK'
        WHEN e.event_no BETWEEN 87 AND 94 THEN 'ADD_TO_CART'
        WHEN e.event_no BETWEEN 95 AND 99 THEN 'ADD_TO_WISHLIST'
        ELSE 'PURCHASE'
    END,

    'seed=priceiq-v2;journey='
        || j.journey_no
        || ';step='
        || e.event_no,

    CASE
        WHEN e.event_no = 1 THEN j.category
        ELSE NULL
    END,

    'sess-seed-v2-' || j.journey_no,

    CASE
        WHEN e.event_no = 1 THEN NULL
        ELSE p.id
    END,

    j.user_id

FROM seed_journeys j

CROSS JOIN generate_series(1, 100) AS e(event_no)

JOIN seed_product_pool p
    ON p.category = j.category
   AND p.brand = j.brand
   AND p.product_rn =
       (
           (
               j.journey_no * 37
               +
               (
                   CASE
                       -- Purchase references cart product 1.
                       WHEN e.event_no = 100 THEN 87

                       -- Odd cart event -> cart product 1.
                       WHEN e.event_no BETWEEN 87 AND 94
                           AND e.event_no % 2 = 1 THEN 87

                       -- Even cart event -> cart product 2.
                       WHEN e.event_no BETWEEN 87 AND 94
                           AND e.event_no % 2 = 0 THEN 88

                       ELSE e.event_no
                   END
               ) * 17
           ) % j.pool_size
       ) + 1;


-- ============================================================
-- 7. PRODUCT STATISTICS
--
-- Views and carts from user_events.
-- Purchases from actual order_items.
-- This keeps statistics consistent with the generated dataset.
-- ============================================================

INSERT INTO product_statistics (
    product_id, view_count, cart_count, purchase_count
)
SELECT
    p.id,

    COALESCE(ev.view_count, 0),
    COALESCE(ev.cart_count, 0),
    COALESCE(oi.purchase_count, 0)

FROM products p

LEFT JOIN (
    SELECT
        product_id,

        COUNT(*) FILTER (
            WHERE event_type = 'PRODUCT_VIEW'
        ) AS view_count,

        COUNT(*) FILTER (
            WHERE event_type = 'ADD_TO_CART'
        ) AS cart_count

    FROM user_events
    WHERE metadata::text LIKE 'seed=priceiq-v2%'
    GROUP BY product_id
) ev ON ev.product_id = p.id

LEFT JOIN (
    SELECT
        product_id,
        SUM(quantity) AS purchase_count
    FROM order_items oi
    JOIN orders o ON o.id = oi.order_id
    WHERE o.order_number LIKE 'ORD-SEED-%'
    GROUP BY product_id
) oi ON oi.product_id = p.id

WHERE p.sku LIKE 'SKU-SEED-%'

ON CONFLICT (product_id) DO UPDATE SET
    view_count = EXCLUDED.view_count,
    cart_count = EXCLUDED.cart_count,
    purchase_count = EXCLUDED.purchase_count;


-- ============================================================
-- 8. PERSONALIZED RECOMMENDATIONS
--
-- Candidate products must:
--   - Belong to the user's preferred category and brand.
--   - Be active.
--   - Have stock available.
--
-- Scoring:
--   View       = 1
--   Click      = 2
--   Wishlist   = 3
--   Cart       = 5
--   Purchase   = 10
--
-- Ranking is deterministic:
--   score DESC, product_id ASC.
-- ============================================================

DELETE FROM user_recommendations ur
USING seed_users su
WHERE ur.user_id = su.id;


WITH user_profiles AS (
    SELECT
        u.id AS user_id,
        c.category,
        c.brands[1 + (((u.user_rn - 1) / 15) % 3)::int] AS brand

    FROM seed_users u

    JOIN seed_catalogue c
        ON c.cat_idx = ((u.user_rn - 1) % 15) + 1
),

event_scores AS (
    SELECT
        user_id,
        product_id,

        SUM(
            CASE event_type
                WHEN 'PRODUCT_VIEW' THEN 1
                WHEN 'PRODUCT_CLICK' THEN 2
                WHEN 'ADD_TO_WISHLIST' THEN 3
                WHEN 'ADD_TO_CART' THEN 5
                WHEN 'PURCHASE' THEN 10
                ELSE 0
            END
        ) AS score

    FROM user_events
    WHERE metadata::text LIKE 'seed=priceiq-v2%'
      AND product_id IS NOT NULL

    GROUP BY user_id, product_id
),

ranked_products AS (
    SELECT
        up.user_id,
        p.id AS product_id,
        COALESCE(es.score, 0) AS score,

        ROW_NUMBER() OVER (
            PARTITION BY up.user_id
            ORDER BY
                COALESCE(es.score, 0) DESC,
                p.id ASC
        ) AS recommendation_rank

    FROM user_profiles up

    JOIN products p
        ON p.category = up.category
       AND p.brand = up.brand
       AND p.active = TRUE
       AND p.stock_quantity > 0

    LEFT JOIN event_scores es
        ON es.user_id = up.user_id
       AND es.product_id = p.id
)

INSERT INTO user_recommendations (
    generated_at, rank, score, product_id, user_id
)
SELECT
    NOW(),
    recommendation_rank,
    score::double precision,
    product_id,
    user_id

FROM ranked_products
WHERE recommendation_rank <= 20;


-- ============================================================
-- 9. UPDATE PLANNER STATISTICS
-- ============================================================

-- Pre-commit validation: recommendation category/brand alignment
WITH user_profiles AS (
    SELECT
        u.id AS user_id,
        c.category,
        c.brands[1 + (((u.user_rn - 1) / 15) % 3)::int] AS brand
    FROM seed_users u
    JOIN seed_catalogue c
        ON c.cat_idx = ((u.user_rn - 1) % 15) + 1
)
SELECT COUNT(*) AS mismatched_recommendations
FROM user_recommendations ur
JOIN user_profiles up ON up.user_id = ur.user_id
JOIN products p ON p.id = ur.product_id
WHERE p.category <> up.category
   OR p.brand <> up.brand;

COMMIT;

ANALYZE users;
ANALYZE products;
ANALYZE product_statistics;
ANALYZE orders;
ANALYZE order_items;
ANALYZE user_events;
ANALYZE user_recommendations;


-- ============================================================
-- 10. ROW COUNT VALIDATION
-- ============================================================

SELECT 'load_users' AS table_name, COUNT(*) AS row_count
FROM users
WHERE email LIKE 'loaduser\_%@priceiq.test' ESCAPE '\'

UNION ALL

SELECT 'seed_products', COUNT(*)
FROM products
WHERE sku LIKE 'SKU-SEED-%'

UNION ALL

SELECT 'seed_product_statistics', COUNT(*)
FROM product_statistics ps
JOIN products p ON p.id = ps.product_id
WHERE p.sku LIKE 'SKU-SEED-%'

UNION ALL

SELECT 'seed_orders', COUNT(*)
FROM orders
WHERE order_number LIKE 'ORD-SEED-%'

UNION ALL

SELECT 'seed_order_items', COUNT(*)
FROM order_items oi
JOIN orders o ON o.id = oi.order_id
WHERE o.order_number LIKE 'ORD-SEED-%'

UNION ALL

SELECT 'seed_events', COUNT(*)
FROM user_events
WHERE metadata::text LIKE 'seed=priceiq-v2%'

UNION ALL

SELECT 'seed_recommendations', COUNT(*)
FROM user_recommendations ur
JOIN users u ON u.id = ur.user_id
WHERE u.email LIKE 'loaduser\_%@priceiq.test' ESCAPE '\';


-- ============================================================
-- 11. DATA CONSISTENCY VALIDATION
-- ============================================================

-- A. Every seeded order should have exactly two items.

SELECT
    o.order_number,
    COUNT(oi.product_id) AS item_count
FROM orders o
LEFT JOIN order_items oi ON oi.order_id = o.id
WHERE o.order_number LIKE 'ORD-SEED-%'
GROUP BY o.id, o.order_number
HAVING COUNT(oi.product_id) <> 2
LIMIT 20;


-- B. Order totals should match item totals + tax + shipping.

SELECT
    o.order_number,
    o.subtotal,
    SUM(oi.total_price) AS calculated_subtotal,
    o.total_amount
FROM orders o
JOIN order_items oi ON oi.order_id = o.id
WHERE o.order_number LIKE 'ORD-SEED-%'
GROUP BY o.id, o.order_number
HAVING o.subtotal <> SUM(oi.total_price)
    OR o.total_amount <> (
        o.subtotal + o.tax_amount + o.shipping_charge
    )
LIMIT 20;


-- C. Every seeded user should have 20 recommendations.

SELECT
    u.email,
    COUNT(ur.product_id) AS recommendation_count
FROM users u
LEFT JOIN user_recommendations ur ON ur.user_id = u.id
WHERE u.email LIKE 'loaduser\_%@priceiq.test' ESCAPE '\'
GROUP BY u.id, u.email
HAVING COUNT(ur.product_id) <> 20
LIMIT 20;


-- D. Check category / brand combinations.

SELECT
    category,
    brand,
    COUNT(*) AS product_count
FROM products
WHERE sku LIKE 'SKU-SEED-%'
GROUP BY category, brand
ORDER BY category, brand;


-- E. Event distribution.

SELECT
    event_type,
    COUNT(*) AS event_count
FROM user_events
WHERE metadata::text LIKE 'seed=priceiq-v2%'
GROUP BY event_type
ORDER BY event_type;


-- F. Check recommendation category/brand alignment.

SELECT COUNT(*) AS mismatched_recommendations
FROM user_recommendations ur
JOIN users u ON u.id = ur.user_id
JOIN products p ON p.id = ur.product_id
WHERE u.email LIKE 'loaduser\_%@priceiq.test' ESCAPE '\'
  AND p.sku LIKE 'SKU-SEED-%'
  AND p.active = FALSE;