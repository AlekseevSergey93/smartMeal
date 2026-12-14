package org.smart.meal.identity;

import jakarta.validation.constraints.NotNull;
import org.smart.meal.catalog.Allergen;

import java.util.Set;

public record AllergiesRequest(@NotNull Set<@NotNull Allergen> allergens) {}
