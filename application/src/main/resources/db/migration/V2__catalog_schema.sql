-- Phase 1: recipe catalog, reference data, import staging, translation cache.
-- Reference tables use the stable EN code as primary key (codes are immutable, see docs/domain).

CREATE EXTENSION IF NOT EXISTS pg_trgm;

-- ---------------------------------------------------------------------------
-- Reference data (+ translations)
-- ---------------------------------------------------------------------------

CREATE TABLE meal_category (
    code VARCHAR(32) PRIMARY KEY
);

CREATE TABLE meal_category_i18n (
    meal_category_code VARCHAR(32) NOT NULL REFERENCES meal_category (code),
    locale             VARCHAR(5)  NOT NULL,
    name               VARCHAR(100) NOT NULL,
    PRIMARY KEY (meal_category_code, locale)
);

CREATE TABLE cuisine (
    code VARCHAR(32) PRIMARY KEY
);

CREATE TABLE cuisine_i18n (
    cuisine_code VARCHAR(32)  NOT NULL REFERENCES cuisine (code),
    locale       VARCHAR(5)   NOT NULL,
    name         VARCHAR(100) NOT NULL,
    PRIMARY KEY (cuisine_code, locale)
);

CREATE TABLE tag (
    code VARCHAR(32) PRIMARY KEY
);

CREATE TABLE tag_i18n (
    tag_code VARCHAR(32)  NOT NULL REFERENCES tag (code),
    locale   VARCHAR(5)   NOT NULL,
    name     VARCHAR(100) NOT NULL,
    PRIMARY KEY (tag_code, locale)
);

CREATE TABLE equipment (
    code VARCHAR(32) PRIMARY KEY
);

CREATE TABLE equipment_i18n (
    equipment_code VARCHAR(32)  NOT NULL REFERENCES equipment (code),
    locale         VARCHAR(5)   NOT NULL,
    name           VARCHAR(100) NOT NULL,
    PRIMARY KEY (equipment_code, locale)
);

-- ---------------------------------------------------------------------------
-- Ingredient (canonical product, not a store item)
-- ---------------------------------------------------------------------------

CREATE TABLE ingredient (
    id               UUID PRIMARY KEY,
    code             VARCHAR(64)  NOT NULL UNIQUE,
    category         VARCHAR(16)  NOT NULL,
    base_unit        VARCHAR(8)   NOT NULL,
    grams_per_piece  NUMERIC(8, 2),
    density_g_per_ml NUMERIC(6, 3),
    kcal_100         NUMERIC(8, 2),
    protein_100      NUMERIC(8, 2),
    fat_100          NUMERIC(8, 2),
    carbs_100        NUMERIC(8, 2),
    fiber_100        NUMERIC(8, 2),
    sugar_100        NUMERIC(8, 2),
    salt_100         NUMERIC(8, 3),
    fdc_id           VARCHAR(32),
    fdc_query        VARCHAR(255),
    nutrient_source  VARCHAR(16),
    is_staple        BOOLEAN      NOT NULL DEFAULT FALSE,
    -- VEGAN | VEGETARIAN (dairy, eggs, honey) | NON_VEGETARIAN (meat, fish, broth, gelatin)
    diet             VARCHAR(16)  NOT NULL DEFAULT 'VEGAN',
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at       TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);

CREATE TABLE ingredient_i18n (
    ingredient_id UUID         NOT NULL REFERENCES ingredient (id) ON DELETE CASCADE,
    locale        VARCHAR(5)   NOT NULL,
    name          VARCHAR(255) NOT NULL,
    PRIMARY KEY (ingredient_id, locale)
);

CREATE TABLE ingredient_alias (
    ingredient_id UUID         NOT NULL REFERENCES ingredient (id) ON DELETE CASCADE,
    locale        VARCHAR(5)   NOT NULL,
    alias         VARCHAR(255) NOT NULL,
    PRIMARY KEY (ingredient_id, locale, alias)
);

CREATE TABLE ingredient_allergen (
    ingredient_id UUID        NOT NULL REFERENCES ingredient (id) ON DELETE CASCADE,
    allergen      VARCHAR(16) NOT NULL,
    PRIMARY KEY (ingredient_id, allergen)
);

-- ---------------------------------------------------------------------------
-- Recipe aggregate
-- ---------------------------------------------------------------------------

CREATE TABLE recipe (
    id                 UUID PRIMARY KEY,
    code               VARCHAR(255) NOT NULL UNIQUE,
    cuisine_code       VARCHAR(32) REFERENCES cuisine (code),
    meal_category      VARCHAR(32) REFERENCES meal_category (code),
    servings           INT          NOT NULL CHECK (servings > 0),
    cook_time_min      INT,
    difficulty         VARCHAR(8),
    image_path         VARCHAR(512),
    source_image_url   VARCHAR(1024),
    source             VARCHAR(16)  NOT NULL,
    source_url         VARCHAR(1024) NOT NULL UNIQUE,
    source_locale      VARCHAR(5)   NOT NULL,
    source_keywords    TEXT,
    source_kcal        NUMERIC(8, 2),
    kcal_portion       NUMERIC(8, 2),
    protein_portion    NUMERIC(8, 2),
    fat_portion        NUMERIC(8, 2),
    carbs_portion      NUMERIC(8, 2),
    fiber_portion      NUMERIC(8, 2),
    availability_score NUMERIC(4, 3),
    duplicate_of       UUID REFERENCES recipe (id),
    status             VARCHAR(16)  NOT NULL,
    created_at         TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at         TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_recipe_status ON recipe (status) WHERE duplicate_of IS NULL;
CREATE INDEX idx_recipe_meal_category ON recipe (meal_category);
CREATE INDEX idx_recipe_cuisine ON recipe (cuisine_code);

CREATE TABLE recipe_i18n (
    recipe_id   UUID         NOT NULL REFERENCES recipe (id) ON DELETE CASCADE,
    locale      VARCHAR(5)   NOT NULL,
    title       VARCHAR(512) NOT NULL,
    description TEXT,
    PRIMARY KEY (recipe_id, locale)
);

-- Title search (lower(title) LIKE '%...%') is served by a trigram index.
CREATE INDEX idx_recipe_i18n_title_trgm ON recipe_i18n USING gin (lower(title) gin_trgm_ops);

-- One row per source ingredient line. ingredient_id stays NULL until the line is matched
-- with a canonical ingredient; original_text is always kept for re-matching.
CREATE TABLE recipe_ingredient (
    recipe_id         UUID          NOT NULL REFERENCES recipe (id) ON DELETE CASCADE,
    position          INT           NOT NULL,
    ingredient_id     UUID REFERENCES ingredient (id),
    name              VARCHAR(512)  NOT NULL,
    quantity          NUMERIC(10, 3),
    unit              VARCHAR(16),
    grams_per_portion NUMERIC(10, 2),
    to_taste          BOOLEAN       NOT NULL DEFAULT FALSE,
    original_text     VARCHAR(1024) NOT NULL,
    PRIMARY KEY (recipe_id, position)
);

CREATE INDEX idx_recipe_ingredient_ingredient ON recipe_ingredient (ingredient_id);

CREATE TABLE recipe_step (
    id               UUID PRIMARY KEY,
    recipe_id        UUID NOT NULL REFERENCES recipe (id) ON DELETE CASCADE,
    number           INT  NOT NULL CHECK (number > 0),
    duration_min     INT,
    image_path       VARCHAR(512),
    source_image_url VARCHAR(1024),
    UNIQUE (recipe_id, number)
);

CREATE TABLE recipe_step_i18n (
    step_id UUID       NOT NULL REFERENCES recipe_step (id) ON DELETE CASCADE,
    locale  VARCHAR(5) NOT NULL,
    text    TEXT       NOT NULL,
    PRIMARY KEY (step_id, locale)
);

CREATE TABLE recipe_tag (
    recipe_id UUID        NOT NULL REFERENCES recipe (id) ON DELETE CASCADE,
    tag_code  VARCHAR(32) NOT NULL REFERENCES tag (code),
    PRIMARY KEY (recipe_id, tag_code)
);

CREATE TABLE recipe_equipment (
    recipe_id      UUID        NOT NULL REFERENCES recipe (id) ON DELETE CASCADE,
    equipment_code VARCHAR(32) NOT NULL REFERENCES equipment (code),
    PRIMARY KEY (recipe_id, equipment_code)
);

CREATE TABLE recipe_allergen (
    recipe_id UUID        NOT NULL REFERENCES recipe (id) ON DELETE CASCADE,
    allergen  VARCHAR(16) NOT NULL,
    PRIMARY KEY (recipe_id, allergen)
);

-- Borderline duplicate pairs waiting for manual review (pair stored once: recipe_id < candidate_id).
CREATE TABLE recipe_duplicate_candidate (
    id                    UUID PRIMARY KEY,
    recipe_id             UUID         NOT NULL REFERENCES recipe (id) ON DELETE CASCADE,
    candidate_id          UUID         NOT NULL REFERENCES recipe (id) ON DELETE CASCADE,
    title_similarity      NUMERIC(4, 3) NOT NULL,
    ingredient_similarity NUMERIC(4, 3) NOT NULL,
    created_at            TIMESTAMP WITH TIME ZONE NOT NULL,
    UNIQUE (recipe_id, candidate_id),
    CHECK (recipe_id < candidate_id)
);

-- ---------------------------------------------------------------------------
-- Import staging: raw payloads allow re-parsing without crawling the site again
-- ---------------------------------------------------------------------------

CREATE TABLE raw_recipe (
    id          UUID PRIMARY KEY,
    source      VARCHAR(16)   NOT NULL,
    url         VARCHAR(1024) NOT NULL UNIQUE,
    payload     JSONB,
    http_status INT,
    status      VARCHAR(16)   NOT NULL,
    error       TEXT,
    recipe_id   UUID REFERENCES recipe (id) ON DELETE SET NULL,
    fetched_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    parsed_at   TIMESTAMP WITH TIME ZONE
);

CREATE INDEX idx_raw_recipe_status ON raw_recipe (source, status);

-- ---------------------------------------------------------------------------
-- i18n: machine translation cache keyed by hash of the source text
-- ---------------------------------------------------------------------------

CREATE TABLE translation_cache (
    source_hash     CHAR(64)   NOT NULL,
    source_locale   VARCHAR(5) NOT NULL,
    target_locale   VARCHAR(5) NOT NULL,
    translated_text TEXT       NOT NULL,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (source_hash, source_locale, target_locale)
);
