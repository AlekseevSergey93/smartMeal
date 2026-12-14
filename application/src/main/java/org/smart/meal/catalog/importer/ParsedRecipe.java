package org.smart.meal.catalog.importer;

import java.math.BigDecimal;
import java.util.List;

/**
 * Source-independent recipe data taken from schema.org/Recipe JSON-LD.
 *
 * @param servings     portions; {@code null} when recipeYield is missing or not a number
 * @param totalTimeMin total time in minutes; {@code null} when unknown
 * @param kcal         calories per portion according to the source
 */
public record ParsedRecipe(
        String name,
        String description,
        String imageUrl,
        Integer servings,
        Integer totalTimeMin,
        List<String> categories,
        List<String> cuisines,
        String keywords,
        BigDecimal kcal,
        List<String> ingredientLines,
        List<Step> steps
) {

    public record Step(String text, String imageUrl) {
    }
}
