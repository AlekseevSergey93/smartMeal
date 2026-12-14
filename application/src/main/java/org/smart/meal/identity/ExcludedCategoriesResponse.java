package org.smart.meal.identity;

import org.smart.meal.catalog.IngredientCategory;

import java.util.Set;

public record ExcludedCategoriesResponse(Set<IngredientCategory> categories) {}
