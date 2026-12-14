-- Phase 2: user profile, daily nutrition target, restrictions, preferences, weight history.
-- All user data is removed together with the user (ON DELETE CASCADE).

ALTER TABLE users ADD COLUMN locale VARCHAR(5) NOT NULL DEFAULT 'en';

-- Body parameters and goal: input of the daily target calculation (see docs/domain/nutrition.md).
CREATE TABLE user_profile (
    user_id        UUID PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
    sex            VARCHAR(8)   NOT NULL,
    birth_date     DATE         NOT NULL,
    height_cm      NUMERIC(5, 1) NOT NULL CHECK (height_cm > 0),
    weight_kg      NUMERIC(5, 1) NOT NULL CHECK (weight_kg > 0),
    activity_level VARCHAR(16)  NOT NULL,
    goal           VARCHAR(16)  NOT NULL,
    updated_at     TIMESTAMP WITH TIME ZONE NOT NULL
);

-- Calculated from the profile, or set manually (is_manual = true: profile changes do not recalculate it).
CREATE TABLE daily_target (
    user_id    UUID PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
    kcal       INT          NOT NULL CHECK (kcal > 0),
    protein    NUMERIC(6, 1) NOT NULL CHECK (protein >= 0),
    fat        NUMERIC(6, 1) NOT NULL CHECK (fat >= 0),
    carbs      NUMERIC(6, 1) NOT NULL CHECK (carbs >= 0),
    is_manual  BOOLEAN      NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE user_allergy (
    user_id  UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    allergen VARCHAR(16) NOT NULL,
    PRIMARY KEY (user_id, allergen)
);

CREATE TABLE user_excluded_ingredient (
    user_id       UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    ingredient_id UUID NOT NULL REFERENCES ingredient (id) ON DELETE CASCADE,
    PRIMARY KEY (user_id, ingredient_id)
);

CREATE TABLE user_preference (
    user_id           UUID PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
    meals_per_day     INT           NOT NULL CHECK (meals_per_day BETWEEN 1 AND 6),
    max_stores        INT           NOT NULL CHECK (max_stores >= 1),
    visit_penalty_eur NUMERIC(10, 2) NOT NULL CHECK (visit_penalty_eur >= 0),
    updated_at        TIMESTAMP WITH TIME ZONE NOT NULL
);

-- Preferred cuisines (empty = any cuisine).
CREATE TABLE user_preference_cuisine (
    user_id      UUID        NOT NULL REFERENCES user_preference (user_id) ON DELETE CASCADE,
    cuisine_code VARCHAR(32) NOT NULL REFERENCES cuisine (code),
    PRIMARY KEY (user_id, cuisine_code)
);

-- One record per day: the last weight set on that day wins.
CREATE TABLE weight_history (
    user_id   UUID          NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    date      DATE          NOT NULL,
    weight_kg NUMERIC(5, 1) NOT NULL CHECK (weight_kg > 0),
    PRIMARY KEY (user_id, date)
);
