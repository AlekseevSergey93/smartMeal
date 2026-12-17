ALTER TABLE store_product ADD COLUMN available BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE store_product_snapshot ADD COLUMN available BOOLEAN NOT NULL DEFAULT TRUE;

ALTER TABLE store ADD COLUMN fees_excluded BOOLEAN NOT NULL DEFAULT FALSE;

INSERT INTO store (id, code, name, type, locale, base_url, enabled, fees_excluded) VALUES
    ('5c0d6f3e-8f3a-4c41-9a51-6d1b8e0a0003', 'SKLAVENITIS_WOLT_KATHOLIKI',
     'Sklavenitis Katholiki (Wolt)', 'ONLINE', 'en', 'https://wolt.com/en/cyp/limassol/venue/sklavenitis-katholiki', TRUE, TRUE),
    ('5c0d6f3e-8f3a-4c41-9a51-6d1b8e0a0004', 'SKLAVENITIS_WOLT_YPSONAS',
     'Sklavenitis Ypsonas (Wolt)', 'ONLINE', 'en', 'https://wolt.com/en/cyp/limassol/venue/sklavenitis-ypsonas', TRUE, TRUE);
