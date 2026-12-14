package org.smart.meal.planning;

import java.math.BigDecimal;

/** Meal position of the plan's days and its share of the daily kcal. */
public record SlotView(int mealNo, MealSlot slot, BigDecimal kcalShare) {
}
