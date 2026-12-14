package org.smart.meal.catalog;

import java.math.BigDecimal;
import java.util.Set;
import java.util.UUID;

/**
 * Restrictions of the recipes that may be planned. Empty sets do not filter.
 *
 * @param categories            meal categories to include; empty = any
 * @param cuisines              cuisines to include; empty = any
 * @param excludedAllergens     recipe must not contain any of these allergens
 * @param excludedIngredientIds recipe must not contain any of these ingredients
 * @param excludedIngredientCategories recipe must not contain an ingredient of these groups
 * @param minAvailability       minimal availability score; recipes whose score is not calculated yet
 *                              ({@code NULL}, before pricing) pass the filter; {@code null} = no filter
 * @param recipeIds             only these recipes; empty = any
 */
public record RecipeCandidateFilter(
        Set<MealCategory> categories,
        Set<Cuisine> cuisines,
        Set<Allergen> excludedAllergens,
        Set<UUID> excludedIngredientIds,
        Set<IngredientCategory> excludedIngredientCategories,
        BigDecimal minAvailability,
        Set<UUID> recipeIds
) {

    public RecipeCandidateFilter {
        categories = categories == null ? Set.of() : Set.copyOf(categories);
        cuisines = cuisines == null ? Set.of() : Set.copyOf(cuisines);
        excludedAllergens = excludedAllergens == null ? Set.of() : Set.copyOf(excludedAllergens);
        excludedIngredientIds = excludedIngredientIds == null ? Set.of() : Set.copyOf(excludedIngredientIds);
        excludedIngredientCategories = excludedIngredientCategories == null ? Set.of()
                : Set.copyOf(excludedIngredientCategories);
        recipeIds = recipeIds == null ? Set.of() : Set.copyOf(recipeIds);
    }
}
