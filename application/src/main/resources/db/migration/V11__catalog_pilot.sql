-- The source and pilot id together identify a resumable batch. Historical rows stay unassigned.
ALTER TABLE raw_recipe ADD COLUMN pilot_id VARCHAR(128);
CREATE INDEX idx_raw_recipe_pilot ON raw_recipe (source, pilot_id, status) WHERE pilot_id IS NOT NULL;

-- A server imposed pause applies to all resources, including the site's image CDN.
CREATE TABLE catalog_source_pause (
    source VARCHAR(16) PRIMARY KEY,
    retry_at TIMESTAMPTZ NOT NULL,
    consecutive_429 INTEGER NOT NULL
);
