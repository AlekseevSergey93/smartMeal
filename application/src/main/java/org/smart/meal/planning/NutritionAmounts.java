package org.smart.meal.planning;

import java.math.BigDecimal;

/** kcal and grams of protein, fat, carbs (rounded to 0.1). */
public record NutritionAmounts(BigDecimal kcal, BigDecimal protein, BigDecimal fat, BigDecimal carbs) {
}
