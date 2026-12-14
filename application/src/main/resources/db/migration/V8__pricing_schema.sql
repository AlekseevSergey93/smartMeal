-- Phase 5: pricing — stores, store products, prices, synchronization runs (see docs/domain/pricing.md, ADR-5).

-- A store (or a reference price source). type REFERENCE is a market-wide price source (e-kalathi: lowest
-- price over the chains of Cyprus): it is used for meal costs and availability, but is not a place to buy
-- (excluded from cart optimization). locale — language of product names on the source.
CREATE TABLE store (
    id                 UUID PRIMARY KEY,
    code               VARCHAR(32)  NOT NULL UNIQUE,
    name               VARCHAR(128) NOT NULL,
    type               VARCHAR(16)  NOT NULL CHECK (type IN ('ONLINE', 'OFFLINE', 'REFERENCE')),
    locale             VARCHAR(5)   NOT NULL,
    base_url           VARCHAR(512),
    delivery_fee       NUMERIC(10, 2),
    free_delivery_from NUMERIC(10, 2),
    min_order          NUMERIC(10, 2),
    enabled            BOOLEAN      NOT NULL
);

INSERT INTO store (id, code, name, type, locale, base_url, enabled) VALUES
    ('5c0d6f3e-8f3a-4c41-9a51-6d1b8e0a0001', 'METRO', 'METRO Supermarkets', 'OFFLINE', 'en',
     'https://www.metro.com.cy', TRUE),
    ('5c0d6f3e-8f3a-4c41-9a51-6d1b8e0a0002', 'EKALATHI', 'e-kalathi (lowest price in Cyprus)', 'REFERENCE', 'en',
     'https://www.e-kalathi.gov.cy', TRUE);

-- A product of a store, identified by (store_id, external_id), never by name.
-- category — department on the source ("Drinks / WINE"): context for matching, non-food is not matched.
-- match_status NULL — not processed by matching yet; CONFIRMED / REJECTED are set by moderation only.
CREATE TABLE store_product (
    id               UUID PRIMARY KEY,
    store_id         UUID           NOT NULL REFERENCES store (id),
    external_id      VARCHAR(128)   NOT NULL,
    name_original    VARCHAR(512)   NOT NULL,
    name_en          VARCHAR(512),
    brand            VARCHAR(128),
    category         VARCHAR(128),
    url              VARCHAR(1024),
    pack_qty         NUMERIC(12, 3) CHECK (pack_qty > 0),
    pack_unit        VARCHAR(8) CHECK (pack_unit IN ('G', 'ML', 'PCS')),
    regular_price    NUMERIC(10, 2) NOT NULL CHECK (regular_price >= 0),
    promo_price      NUMERIC(10, 2) CHECK (promo_price >= 0),
    promo_label      VARCHAR(64),
    promo_until      DATE,
    ingredient_id    UUID REFERENCES ingredient (id),
    match_confidence NUMERIC(4, 3) CHECK (match_confidence BETWEEN 0 AND 1),
    match_status     VARCHAR(16) CHECK (match_status IN ('AUTO', 'CONFIRMED', 'REJECTED', 'PENDING')),
    is_deleted       BOOLEAN        NOT NULL,
    first_seen_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    last_seen_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_store_product_external UNIQUE (store_id, external_id),
    CONSTRAINT ck_store_product_pack CHECK ((pack_qty IS NULL) = (pack_unit IS NULL))
);

CREATE INDEX idx_store_product_ingredient ON store_product (ingredient_id) WHERE ingredient_id IS NOT NULL;
CREATE INDEX idx_store_product_match_status ON store_product (match_status);

CREATE TABLE store_product_i18n (
    store_product_id UUID         NOT NULL REFERENCES store_product (id) ON DELETE CASCADE,
    locale           VARCHAR(5)   NOT NULL,
    name             VARCHAR(512) NOT NULL,
    PRIMARY KEY (store_product_id, locale)
);

-- Observed prices: a row when a product is first seen and on every change of its regular or promo price.
CREATE TABLE price_history (
    id               BIGSERIAL PRIMARY KEY,
    store_product_id UUID           NOT NULL REFERENCES store_product (id) ON DELETE CASCADE,
    regular_price    NUMERIC(10, 2) NOT NULL,
    promo_price      NUMERIC(10, 2),
    captured_at      TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_price_history_product ON price_history (store_product_id, captured_at);

CREATE TABLE scrape_run (
    id            UUID PRIMARY KEY,
    store_id      UUID        NOT NULL REFERENCES store (id),
    started_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    finished_at   TIMESTAMP WITH TIME ZONE,
    status        VARCHAR(16) NOT NULL CHECK (status IN ('RUNNING', 'SUCCESS', 'FAILED', 'ABORTED')),
    items_found   INT,
    added         INT,
    removed       INT,
    price_changed INT,
    error         TEXT
);

CREATE INDEX idx_scrape_run_store ON scrape_run (store_id, started_at);

-- Raw result of a scrape (NFR-05): kept for re-processing without scraping the site again,
-- removed after smartmeal.pricing.sync.snapshot-retention.
CREATE TABLE store_product_snapshot (
    run_id        UUID           NOT NULL REFERENCES scrape_run (id) ON DELETE CASCADE,
    store_id      UUID           NOT NULL REFERENCES store (id),
    external_id   VARCHAR(128)   NOT NULL,
    name          VARCHAR(512)   NOT NULL,
    brand         VARCHAR(128),
    category      VARCHAR(128),
    url           VARCHAR(1024),
    pack_qty      NUMERIC(12, 3),
    pack_unit     VARCHAR(8),
    regular_price NUMERIC(10, 2) NOT NULL,
    promo_price   NUMERIC(10, 2),
    promo_label   VARCHAR(64),
    promo_until   DATE,
    PRIMARY KEY (run_id, external_id)
);

-- ShedLock (NFR-04): a scheduled sync of a store never runs twice at the same time.
CREATE TABLE shedlock (
    name       VARCHAR(64)  NOT NULL PRIMARY KEY,
    lock_until TIMESTAMP    NOT NULL,
    locked_at  TIMESTAMP    NOT NULL,
    locked_by  VARCHAR(255) NOT NULL
);
