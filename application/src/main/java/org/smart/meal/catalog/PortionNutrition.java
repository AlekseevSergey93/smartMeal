package org.smart.meal.catalog;

import java.math.BigDecimal;

/** Calculated nutrition of one portion: kcal and grams of protein, fat, carbs, fiber. */
public record PortionNutrition(BigDecimal kcal, BigDecimal protein, BigDecimal fat, BigDecimal carbs, BigDecimal fiber) {
}
