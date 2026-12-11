-- Runs before every migrate. Repairs legacy rows that would violate the
-- constraints added in V3. The guards keep a fresh database untouched: at this
-- point V1 may not have created the tables yet.
--
-- This exists because some environments were initialized by an older build with
-- ddl-auto, then adopted Flyway with baseline-on-migrate. Those tables can hold
-- products and reviews that predate the V3 invariants.

DO $$
BEGIN
    IF to_regclass('public.products') IS NOT NULL THEN
        -- Base price and current price must both be positive.
        UPDATE products
        SET base_price = GREATEST(COALESCE(current_price, 0.01), 0.01)
        WHERE base_price IS NULL OR base_price <= 0;

        UPDATE products
        SET current_price = GREATEST(COALESCE(base_price, 0.01), 0.01)
        WHERE current_price IS NULL OR current_price <= 0;

        -- Stock cannot be negative.
        UPDATE products
        SET stock_quantity = 0
        WHERE stock_quantity IS NULL OR stock_quantity < 0;

        -- Only touch the pricing bounds when a legacy schema already has them.
        IF EXISTS (
            SELECT 1
            FROM information_schema.columns
            WHERE table_schema = 'public'
              AND table_name = 'products'
              AND column_name = 'min_price'
        ) THEN
            UPDATE products
            SET min_price = NULL
            WHERE min_price IS NOT NULL AND min_price <= 0;

            UPDATE products
            SET min_price = current_price
            WHERE min_price IS NOT NULL AND min_price > current_price;

            UPDATE products
            SET max_price = NULL
            WHERE max_price IS NOT NULL
              AND max_price < COALESCE(min_price, current_price);
        END IF;
    END IF;

    -- A user can only review a product once.
    IF to_regclass('public.reviews') IS NOT NULL THEN
        DELETE FROM reviews older
        USING reviews newer
        WHERE older.id > newer.id
          AND older.user_id = newer.user_id
          AND older.product_id = newer.product_id;
    END IF;
END $$;
