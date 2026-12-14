package org.smart.meal.shopping;

import org.smart.meal.catalog.IngredientCategory;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * One position of the shopping list.
 *
 * @param ingredientCode   canonical ingredient code, {@code null} for a recipe line not matched with one
 * @param name             ingredient name in the requested locale (source name when not matched)
 * @param category         ingredient category (store section), {@code null} when not matched
 * @param quantity         amount in {@code unit}, rounded up; {@code null} when the weight is unknown
 * @param unit             unit of {@code quantity}, {@code null} together with it
 * @param grams            exact total weight, {@code null} when unknown
 * @param amountIncomplete some meals use the ingredient in an amount without a known weight (can, to taste)
 * @param staple           usually available at home: shown in the "check at home" block
 * @param include          the position is to be bought
 */
public record ShoppingItemResponse(
        UUID id,
        String ingredientCode,
        String name,
        IngredientCategory category,
        BigDecimal quantity,
        ShoppingUnit unit,
        BigDecimal grams,
        boolean amountIncomplete,
        boolean staple,
        boolean include
) {
}
