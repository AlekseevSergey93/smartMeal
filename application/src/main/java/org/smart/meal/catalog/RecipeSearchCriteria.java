package org.smart.meal.catalog;

import java.util.Set;

/**
 * Recipe list filters; {@code null} / empty values do not filter.
 *
 * @param query             substring of the title (any locale)
 * @param tags              recipe must have all of these tags
 * @param excludeEquipment  recipe must not need any of these
 * @param excludeAllergens  recipe must not contain any of these
 * @param status            exact status; by default all except HIDDEN
 * @param includeDuplicates include recipes linked to a canonical recipe
 */
public record RecipeSearchCriteria(
        String query,
        Cuisine cuisine,
        MealCategory category,
        Set<Tag> tags,
        Integer maxCookTime,
        Set<Equipment> excludeEquipment,
        Set<Allergen> excludeAllergens,
        RecipeStatus status,
        boolean includeDuplicates
) {
}
