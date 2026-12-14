package org.smart.meal.planning;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Puts a recipe into a meal position (replacement or manual assembly).
 *
 * @param portionMultiplier within {@code smartmeal.planning.portion.min..max}; {@code null} = fitted
 *                          to the replaced meal's kcal (or to the slot target for an empty position)
 */
public record SetMealRequest(
        @NotNull UUID recipeId,
        @Digits(integer = 1, fraction = 2) BigDecimal portionMultiplier
) {
}
