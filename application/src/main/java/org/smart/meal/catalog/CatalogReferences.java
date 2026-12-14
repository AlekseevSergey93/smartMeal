package org.smart.meal.catalog;

import java.util.List;

/** Localized reference data for filters. */
public record CatalogReferences(
        List<LocalizedCode> cuisines,
        List<LocalizedCode> mealCategories,
        List<LocalizedCode> tags,
        List<LocalizedCode> equipment,
        List<LocalizedCode> ingredientCategories
) {
}
