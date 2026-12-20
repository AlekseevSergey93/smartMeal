-- Keep existing preferences usable when the maximum number of stores drops to five.
UPDATE user_preference
SET max_stores = 5, updated_at = CURRENT_TIMESTAMP
WHERE max_stores > 5;

ALTER TABLE user_preference
    ADD CONSTRAINT user_preference_store_limit CHECK (max_stores <= 5);
