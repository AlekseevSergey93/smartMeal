package org.smart.meal.identity;

import org.smart.meal.catalog.Allergen;

import java.util.Set;

public record AllergiesResponse(Set<Allergen> allergens) {}
