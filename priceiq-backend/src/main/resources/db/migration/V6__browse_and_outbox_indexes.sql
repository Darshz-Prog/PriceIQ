-- Browse & Retention Indexes
CREATE INDEX IF NOT EXISTS idx_products_category_price ON products (category, current_price);
CREATE INDEX IF NOT EXISTS idx_products_brand ON products (brand);
CREATE INDEX IF NOT EXISTS idx_outbox_events_published_at ON outbox_events (published_at) WHERE status = 'PUBLISHED';
CREATE INDEX IF NOT EXISTS idx_processed_events_processed_at ON processed_events (processed_at);
