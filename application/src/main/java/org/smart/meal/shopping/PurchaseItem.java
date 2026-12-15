package org.smart.meal.shopping;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * A position of the shopping list that is to be bought ({@code include = true}), input of cart optimization.
 *
 * @param ingredientId canonical ingredient, {@code null} for a recipe line not matched with one
 * @param name         ingredient name in the requested locale (source name when not matched)
 * @param grams        total weight, {@code null} when unknown (then at least one pack is needed)
 */
public record PurchaseItem(UUID itemId, UUID ingredientId, String name, BigDecimal grams) {
}
