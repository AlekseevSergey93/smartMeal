package org.smart.meal.catalog;

import java.util.UUID;

/** Canonical ingredient reference with its name in the requested locale. */
public record IngredientRef(UUID id, String code, String name) {
}
