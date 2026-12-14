package org.smart.meal.catalog;

import java.util.Objects;
import java.util.UUID;

/**
 * Compact recipe data for meal planning: everything the generator needs, without texts.
 *
 * @param nutrition calculated nutrition of one portion (never {@code null} for a candidate)
 */
public record RecipeCandidate(
        UUID id,
        MealCategory category,
        Cuisine cuisine,
        PortionNutrition nutrition
) {

    public RecipeCandidate {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(category, "category");
        Objects.requireNonNull(nutrition, "nutrition");
    }
}
