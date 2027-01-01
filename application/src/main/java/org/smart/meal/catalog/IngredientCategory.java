package org.smart.meal.catalog;

/**
 * Group of canonical ingredients (reference data with translations, see docs/domain/ingredient.md).
 * Users can exclude whole groups, e.g. all {@link #MEAT} or {@link #FISH}.
 */
public enum IngredientCategory {
    MEAT,
    FISH,
    DAIRY,
    VEGETABLE,
    FRUIT,
    GRAIN,
    SPICE,
    OIL,
    ALCOHOL,
    OTHER
}
