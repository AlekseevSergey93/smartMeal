package org.smart.meal.planning;

import java.math.BigDecimal;
import java.util.List;

/**
 * Menu variant of a day.
 *
 * @param score           lower is better (deviation from the target, budget overrun, repeats)
 * @param withinTolerance kcal and macros are within the configured tolerances
 * @param remaining       daily target minus totals (negative = over the target)
 * @param estCostEur      {@code null} while prices are unknown
 * @param meals           filled positions; a manual day may have empty ones
 */
public record VariantResponse(
        int dayNo,
        int variantNo,
        boolean manual,
        boolean selected,
        BigDecimal score,
        boolean withinTolerance,
        NutritionAmounts totals,
        NutritionAmounts remaining,
        BigDecimal estCostEur,
        List<PlannedMealResponse> meals
) {
}
