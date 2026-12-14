package org.smart.meal.nutrition;

/**
 * Nutrient data of a food from an external database.
 *
 * @param sourceId    identifier in the source database (FDC id)
 * @param description food description in the source database
 * @param per100g     nutrients per 100 g
 */
public record FoodNutrients(String sourceId, String description, NutritionFacts per100g) {
}
