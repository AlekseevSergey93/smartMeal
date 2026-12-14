package org.smart.meal.nutrition;

import java.math.BigDecimal;
import java.util.Objects;

/** Daily energy (kcal) and macronutrient (grams) target. */
public record NutritionTarget(
        int kcal,
        BigDecimal protein,
        BigDecimal fat,
        BigDecimal carbs
) {

    public NutritionTarget {
        Objects.requireNonNull(protein, "protein");
        Objects.requireNonNull(fat, "fat");
        Objects.requireNonNull(carbs, "carbs");
    }
}
