-- Phase 17: venue rank 12 and ranks 14–25 from docs/wolt-limassol-grocery.md (2026-12-17).
-- Together with the V16 pilot this gives the 25 largest venues. Direct METRO, all other rollout
-- settings and existing catalogues stay untouched.
UPDATE store SET enabled = true
WHERE NOT enabled AND wolt_slug IN (
    'plus-discount-shop-havouza',
    'plus-discount-shop-germasogeia',
    'plus-discount-shop-misiaouli',
    'all-organic-kolonakiou',
    'berezka-retail-germasogeia',
    'fresh-market-limassol',
    'berezka-cuisine-store-modestou-panteli',
    'alpha-sigma-supermarket',
    'berezka-store-four-seasons',
    'berezka-pafou-retail',
    'kamboh-mini-market',
    'freska-supermaket',
    'damn-mini-market'
);
