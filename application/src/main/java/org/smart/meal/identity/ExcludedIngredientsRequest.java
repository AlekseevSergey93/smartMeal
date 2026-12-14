package org.smart.meal.identity;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Set;

/** @param ingredientCodes canonical ingredient codes of the catalog (e.g. {@code chicken_breast}) */
public record ExcludedIngredientsRequest(@NotNull @Size(max = 500) Set<@NotBlank String> ingredientCodes) {}
