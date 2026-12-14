-- Phase 3: meal plans (see docs/domain/meal-planning.md) and the Spring Modulith event publication registry.

-- Plan of 1 / 3 / 7 days starting at start_date. Targets and budget are the generation parameters
-- (taken from the request or the user's daily target / preferences). Restrictions (allergies,
-- excluded ingredients and categories) are not copied: every action reads the current profile.
CREATE TABLE meal_plan (
    id             UUID PRIMARY KEY,
    user_id        UUID          NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    start_date     DATE          NOT NULL,
    days           INT           NOT NULL CHECK (days IN (1, 3, 7)),
    meals_per_day  INT           NOT NULL CHECK (meals_per_day BETWEEN 1 AND 6),
    kcal_target    INT           NOT NULL CHECK (kcal_target > 0),
    protein_target NUMERIC(6, 1) NOT NULL CHECK (protein_target >= 0),
    fat_target     NUMERIC(6, 1) NOT NULL CHECK (fat_target >= 0),
    carbs_target   NUMERIC(6, 1) NOT NULL CHECK (carbs_target >= 0),
    budget_eur     NUMERIC(10, 2) CHECK (budget_eur > 0),
    status         VARCHAR(16)   NOT NULL,
    version        BIGINT        NOT NULL,
    created_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    confirmed_at   TIMESTAMP WITH TIME ZONE
);

-- Repeat check reads the confirmed plans of a user around a date range.
CREATE INDEX idx_meal_plan_user ON meal_plan (user_id, status, start_date);

-- Cuisines of the plan (empty = any cuisine).
CREATE TABLE meal_plan_cuisine (
    plan_id      UUID        NOT NULL REFERENCES meal_plan (id) ON DELETE CASCADE,
    cuisine_code VARCHAR(32) NOT NULL REFERENCES cuisine (code),
    PRIMARY KEY (plan_id, cuisine_code)
);

-- DayVariant: one generated (or manually assembled) menu of a day. Totals and score are recalculated
-- from the planned meals on every change; est_cost_eur is NULL while prices are unknown (pricing, phase 5).
CREATE TABLE meal_plan_variant (
    id            UUID PRIMARY KEY,
    plan_id       UUID          NOT NULL REFERENCES meal_plan (id) ON DELETE CASCADE,
    day_no        INT           NOT NULL CHECK (day_no BETWEEN 1 AND 7),
    variant_no    INT           NOT NULL CHECK (variant_no > 0),
    manual        BOOLEAN       NOT NULL,
    total_kcal    NUMERIC(8, 1) NOT NULL,
    total_protein NUMERIC(8, 1) NOT NULL,
    total_fat     NUMERIC(8, 1) NOT NULL,
    total_carbs   NUMERIC(8, 1) NOT NULL,
    est_cost_eur  NUMERIC(10, 2),
    score         NUMERIC(12, 4),
    selected      BOOLEAN       NOT NULL,
    UNIQUE (plan_id, day_no, variant_no)
);

-- At most one selected variant per day.
CREATE UNIQUE INDEX uq_meal_plan_variant_selected ON meal_plan_variant (plan_id, day_no) WHERE selected;

-- Recipe in a meal position of the day (meal_no 1..meals_per_day; slot follows from the plan's
-- calorie distribution). A missing row = empty position of a manual day.
CREATE TABLE planned_meal (
    id                 UUID PRIMARY KEY,
    variant_id         UUID         NOT NULL REFERENCES meal_plan_variant (id) ON DELETE CASCADE,
    meal_no            INT          NOT NULL CHECK (meal_no BETWEEN 1 AND 6),
    slot               VARCHAR(16)  NOT NULL,
    recipe_id          UUID         NOT NULL REFERENCES recipe (id),
    portion_multiplier NUMERIC(4, 2) NOT NULL CHECK (portion_multiplier > 0),
    UNIQUE (variant_id, meal_no)
);

CREATE INDEX idx_planned_meal_recipe ON planned_meal (recipe_id);

-- Spring Modulith event publication registry (schema of spring-modulith-events-jdbc 1.4, PostgreSQL):
-- events for transactional listeners are stored in the publishing transaction and completed after
-- the listener succeeds; incomplete publications can be resubmitted.
CREATE TABLE event_publication (
    id               UUID NOT NULL,
    listener_id      TEXT NOT NULL,
    event_type       TEXT NOT NULL,
    serialized_event TEXT NOT NULL,
    publication_date TIMESTAMP WITH TIME ZONE NOT NULL,
    completion_date  TIMESTAMP WITH TIME ZONE,
    PRIMARY KEY (id)
);

CREATE INDEX event_publication_serialized_event_hash_idx ON event_publication USING hash (serialized_event);
CREATE INDEX event_publication_by_completion_date_idx ON event_publication (completion_date);
