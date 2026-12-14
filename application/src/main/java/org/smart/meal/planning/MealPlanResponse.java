package org.smart.meal.planning;

import org.smart.meal.catalog.Cuisine;
import org.smart.meal.nutrition.NutritionTarget;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Meal plan with all day variants.
 *
 * @param selectedCostEur    cost of the selected variants; {@code null} while prices are unknown
 * @param remainingBudgetEur budget minus {@code selectedCostEur}; {@code null} without budget or prices
 */
public record MealPlanResponse(
        UUID id,
        MealPlanStatus status,
        LocalDate startDate,
        int days,
        int mealsPerDay,
        NutritionTarget target,
        BigDecimal budgetEur,
        Set<Cuisine> cuisines,
        List<SlotView> slots,
        List<DayResponse> dayPlans,
        BigDecimal selectedCostEur,
        BigDecimal remainingBudgetEur,
        OffsetDateTime createdAt,
        OffsetDateTime confirmedAt
) {
}
