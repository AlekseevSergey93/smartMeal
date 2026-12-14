-- Phase 4: shopping list of a confirmed meal plan (see docs/domain/shopping.md).

-- One list per confirmed plan: built by the MealPlanSelected listener; the unique meal_plan_id makes
-- a repeated delivery of the event (at-least-once) a no-op. user_id and the period are copied from the
-- event, so the list is read without querying planning.
CREATE TABLE shopping_list (
    id           UUID PRIMARY KEY,
    meal_plan_id UUID NOT NULL UNIQUE REFERENCES meal_plan (id) ON DELETE CASCADE,
    user_id      UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    start_date   DATE NOT NULL,
    days         INT  NOT NULL CHECK (days > 0),
    created_at   TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_shopping_list_user ON shopping_list (user_id, created_at);

-- Total amount of one ingredient over all meals of the plan. Lines not matched with a canonical
-- ingredient are kept (ingredient_id NULL, grouped by name) so nothing silently disappears from the list.
-- total_grams is NULL when no line of the item has a known weight; amount_incomplete — some lines have none.
-- Staples (salt, spices, oil) are shown as "check at home" and are not included by default.
CREATE TABLE shopping_item (
    id                UUID PRIMARY KEY,
    list_id           UUID          NOT NULL REFERENCES shopping_list (id) ON DELETE CASCADE,
    ingredient_id     UUID REFERENCES ingredient (id),
    name              VARCHAR(512)  NOT NULL,
    total_grams       NUMERIC(12, 2) CHECK (total_grams >= 0),
    amount_incomplete BOOLEAN       NOT NULL,
    is_staple         BOOLEAN       NOT NULL,
    include           BOOLEAN       NOT NULL
);

CREATE INDEX idx_shopping_item_list ON shopping_item (list_id);
CREATE UNIQUE INDEX uq_shopping_item_ingredient ON shopping_item (list_id, ingredient_id)
    WHERE ingredient_id IS NOT NULL;
