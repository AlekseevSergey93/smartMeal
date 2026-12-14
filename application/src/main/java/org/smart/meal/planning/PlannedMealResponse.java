package org.smart.meal.planning;

import org.smart.meal.catalog.RecipeSummary;

import java.math.BigDecimal;

/**
 * @param nutrition portion nutrition × multiplier
 * @param costEur   {@code null} while prices are unknown
 * @param recipe    {@code null} if the recipe no longer exists in the catalog
 */
public record PlannedMealResponse(
        int mealNo,
        MealSlot slot,
        BigDecimal portionMultiplier,
        NutritionAmounts nutrition,
        BigDecimal costEur,
        RecipeSummary recipe
) {
}
