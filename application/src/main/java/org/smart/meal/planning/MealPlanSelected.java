package org.smart.meal.planning;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Published when a meal plan is confirmed. Carries the selected meals, so listeners (shopping) do not
 * have to query the plan back. Stored in the Spring Modulith event publication registry.
 */
public record MealPlanSelected(
        UUID planId,
        UUID userId,
        LocalDate startDate,
        int days,
        List<Meal> meals
) {

    public MealPlanSelected {
        meals = List.copyOf(meals);
    }

    public record Meal(LocalDate date, int dayNo, int mealNo, MealSlot slot, UUID recipeId,
                       BigDecimal portionMultiplier) {
    }
}
