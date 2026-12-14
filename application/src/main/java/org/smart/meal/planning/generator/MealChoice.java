package org.smart.meal.planning.generator;

import org.smart.meal.planning.MealSlot;

import java.math.BigDecimal;
import java.util.UUID;

public record MealChoice(int mealNo, MealSlot slot, UUID recipeId, BigDecimal portionMultiplier) {
}
