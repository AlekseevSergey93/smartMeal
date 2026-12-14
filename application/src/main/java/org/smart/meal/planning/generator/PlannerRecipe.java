package org.smart.meal.planning.generator;

import org.smart.meal.catalog.MealCategory;

import java.util.UUID;

/**
 * Recipe as seen by the generator.
 *
 * @param portion     nutrition of one portion
 * @param portionCost cost of one portion in EUR, {@code null} while prices are unknown
 */
public record PlannerRecipe(UUID id, MealCategory category, Macros portion, Double portionCost) {
}
