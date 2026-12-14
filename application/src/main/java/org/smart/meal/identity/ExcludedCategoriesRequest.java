package org.smart.meal.identity;

import jakarta.validation.constraints.NotNull;
import org.smart.meal.catalog.IngredientCategory;

import java.util.Set;

/** @param categories ingredient groups to exclude; names come from {@code GET /api/v1/catalog/references} */
public record ExcludedCategoriesRequest(@NotNull Set<@NotNull IngredientCategory> categories) {}
