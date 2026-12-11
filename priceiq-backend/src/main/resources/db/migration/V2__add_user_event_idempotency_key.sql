ALTER TABLE user_events
    ADD COLUMN IF NOT EXISTS idempotency_key VARCHAR(255);

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'uk_user_events_idempotency_key'
    ) THEN
        ALTER TABLE user_events
            ADD CONSTRAINT uk_user_events_idempotency_key UNIQUE (idempotency_key);
    END IF;
END $$;
