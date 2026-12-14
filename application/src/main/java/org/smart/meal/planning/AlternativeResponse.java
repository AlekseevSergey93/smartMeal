package org.smart.meal.planning;

import org.smart.meal.catalog.RecipeSummary;

import java.math.BigDecimal;

/**
 * Replacement candidate for a meal position.
 *
 * @param portionMultiplier fitted to the replaced meal's kcal (slot target for an empty position)
 * @param distance          closeness to the replaced meal by kcal, macros and cost; lower is closer
 */
public record AlternativeResponse(
        BigDecimal portionMultiplier,
        NutritionAmounts nutrition,
        BigDecimal costEur,
        BigDecimal distance,
        RecipeSummary recipe
) {
}
