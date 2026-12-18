-- Phase 14: the eleven largest venues plus Sklavenitis Katholiki (rank 13).
-- Direct METRO, all other rollout settings and existing catalogues stay untouched.
UPDATE store SET enabled = true
WHERE NOT enabled AND wolt_slug IN (
    'the-fresh-market-mas',
    'metro-express-agias-fylaxeos',
    'metro-express-mouttagiaka',
    'alion-and-more-limassol',
    'wolt-market-limassol-west1',
    'wolt-market-agios-athanasios',
    'froutaria-loizos',
    '4-ways-market',
    'the-fresh-market-mas-germasogeia',
    'sklavenitis-ypsonas',
    'wolt-market-limassol-central',
    'sklavenitis-katholiki'
);
