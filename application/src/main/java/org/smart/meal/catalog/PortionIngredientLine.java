package org.smart.meal.catalog;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

/**
 * One ingredient line of a recipe for one portion (e.g. for the shopping list).
 *
 * @param ingredientId    canonical ingredient, {@code null} when the line is not matched
 * @param name            name of the line in the source language
 * @param gramsPerPortion weight per portion, {@code null} when it cannot be derived (can, package, to taste)
 * @param staple          the matched ingredient is usually available at home; {@code false} when not matched
 */
public record PortionIngredientLine(
        UUID recipeId,
        UUID ingredientId,
        String name,
        BigDecimal gramsPerPortion,
        boolean toTaste,
        boolean staple
) {

    public PortionIngredientLine {
        Objects.requireNonNull(recipeId, "recipeId");
        Objects.requireNonNull(name, "name");
    }
}
