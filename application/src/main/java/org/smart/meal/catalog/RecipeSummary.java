package org.smart.meal.catalog;

import java.util.List;
import java.util.UUID;

/**
 * Recipe card in lists.
 *
 * @param locale   locale of the texts (differs from the requested one when no translation exists)
 * @param imageUrl local photo URL, {@code null} until the photo is downloaded
 * @param nutrition per portion, {@code null} while it cannot be calculated
 */
public record RecipeSummary(
        UUID id,
        String code,
        String locale,
        String title,
        LocalizedCode cuisine,
        LocalizedCode category,
        Integer cookTimeMin,
        Difficulty difficulty,
        int servings,
        String imageUrl,
        PhotoCredit photoCredit,
        PortionNutrition nutrition,
        List<LocalizedCode> tags,
        RecipeStatus status
) {
}
