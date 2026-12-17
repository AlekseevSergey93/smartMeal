-- Keep the existing branch IDs, codes and activation settings (V10).
ALTER TABLE store
    ALTER COLUMN code TYPE VARCHAR(48),
    ADD COLUMN wolt_slug VARCHAR(128);

CREATE UNIQUE INDEX uq_store_wolt_slug ON store (wolt_slug) WHERE wolt_slug IS NOT NULL;

UPDATE store SET wolt_slug = 'sklavenitis-katholiki' WHERE code = 'SKLAVENITIS_WOLT_KATHOLIKI';
UPDATE store SET wolt_slug = 'sklavenitis-ypsonas' WHERE code = 'SKLAVENITIS_WOLT_YPSONAS';

-- docs/wolt-limassol-grocery.md (2026-12-17). Activate the new venues in later rollout phases.
WITH venues(slug, name) AS (VALUES
    ('the-fresh-market-mas', 'The Fresh Market MAS Germasogeia'),
    ('metro-express-agias-fylaxeos', 'METRO Express Agias Fylaxeos'),
    ('metro-express-mouttagiaka', 'METRO Express Mouttagiaka'),
    ('alion-and-more-limassol', 'Alion & More Limassol'),
    ('wolt-market-limassol-west1', 'Wolt Market Limassol West'),
    ('wolt-market-agios-athanasios', 'Wolt Market Agios Athanasios'),
    ('froutaria-loizos', 'Froutaria Loizos Supermarket'),
    ('4-ways-market', '4 Ways Market'),
    ('the-fresh-market-mas-germasogeia', 'The Fresh Market MAS Dasoudi'),
    ('wolt-market-limassol-central', 'Wolt Market Limassol Central'),
    ('plus-discount-shop-havouza', 'Plus Discount Market Havouza'),
    ('plus-discount-shop-germasogeia', 'Plus Discount Market Germasogeia'),
    ('plus-discount-shop-misiaouli', 'Plus Discount Market Misiaoulli'),
    ('all-organic-kolonakiou', 'All Organic Market Kolonakiou'),
    ('berezka-retail-germasogeia', 'Berezka Store Germasogeia'),
    ('fresh-market-limassol', 'Fresh Market Limassol'),
    ('berezka-cuisine-store-modestou-panteli', 'Berezka Store Modestou Panteli'),
    ('alpha-sigma-supermarket', 'Alpha Sigma Supermarket Enaerios'),
    ('berezka-store-four-seasons', 'Berezka Store Four Seasons'),
    ('berezka-pafou-retail', 'Berezka Store Pafou Street'),
    ('kamboh-mini-market', 'Kamboh International Mini Market'),
    ('freska-supermaket', 'Freska Supermarket'),
    ('damn-mini-market', 'D.A.M.N Mini Market'),
    ('mini-mix-market-limassol', 'Mini Mix Market Limassol'),
    ('mini-mix-market-germasogia', 'Mini Mix Market Germasogia'),
    ('mini-mix-market-griva-digeni', 'Mini Mix Market Griva Digeni'),
    ('berezka-limassol-marina-retail', 'Berezka Store Marina'),
    ('froutopia-limassol', 'Froutopia Limassol'),
    ('kioskys-store', 'Kiosky''s'),
    ('marinelli', 'Marinelli Supermarket'),
    ('foodsaver-mesa-geitonia', 'Foodhaus Mesa Geitonia'),
    ('foodsaver-germasogeia', 'Foodhaus Germasogeia'),
    ('bio-corner-grocery', 'Bio Corner Grocery'),
    ('berezka-store-christaki', 'Berezka Store Christaki'),
    ('berezka-retail', 'Berezka Store Makariou'),
    ('mansura-supermarket', 'Mansura Supermarket'),
    ('oriental-food-store', 'Asian Mini Mix'),
    ('farmhouse-mini-market', 'Farmhouse Mini Market'),
    ('cms-kiosk', 'Kiosk CMS'),
    ('mansura-supermarket-amathountos', 'Mansura Supermarket Amathountos'),
    ('multicook-griva-digeni', 'Multicook Griva Digeni'),
    ('little-asia-grocery-store', 'Little Asia Grocery Store'),
    ('kosher-limassol', 'Kosher Limassol'),
    ('multi-cook-amathountos', 'Multicook Amathountos'),
    ('multicook-germasogeia', 'Multicook Germasogeia'),
    ('a-m-the-brothers-kiosk', 'A & M The Brothers Kiosk'),
    ('arodasi-kiosk-agios-ioannis', 'Arodasi Kiosk Agios Ioannis'),
    ('fresh-market-by-nook', 'Fresh Market by Nook'),
    ('marks-spencer-food-market-limassol', 'Marks & Spencer Food Market Limassol'),
    ('slavianka-supermarket', 'Slavianka Supermarket'),
    ('the-spanish-shop-west', 'Spanish Foods Makariou')
)
INSERT INTO store (id, code, name, type, locale, base_url, wolt_slug, fees_excluded, enabled)
SELECT gen_random_uuid(), 'WOLT_' || upper(replace(slug, '-', '_')), name || ' (Wolt)', 'ONLINE', 'en',
       'https://wolt.com/en/cyp/limassol/venue/' || slug, slug, TRUE, FALSE
FROM venues;
