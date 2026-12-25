package org.smart.meal.catalog;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Full recipe: ingredients are given for one portion.
 *
 * @param locale     locale of the texts (differs from the requested one when no translation exists)
 * @param sourceKcal kcal per portion according to the source (for comparison)
 */
public record RecipeDetails(
        UUID id,
        String code,
        String locale,
        String title,
        String description,
        LocalizedCode cuisine,
        LocalizedCode category,
        Integer cookTimeMin,
        Difficulty difficulty,
        int servings,
        String imageUrl,
        PhotoCredit photoCredit,
        PortionNutrition nutrition,
        BigDecimal sourceKcal,
        List<LocalizedCode> tags,
        List<LocalizedCode> equipment,
        Set<Allergen> allergens,
        RecipeStatus status,
        RecipeSource source,
        String sourceUrl,
        UUID duplicateOf,
        List<RecipeIngredientView> ingredients,
        List<RecipeStepView> steps
) {
}
