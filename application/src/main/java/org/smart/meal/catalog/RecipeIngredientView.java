package org.smart.meal.catalog;

import java.math.BigDecimal;

/**
 * Ingredient amount for the requested number of portions.
 *
 * @param ingredientCode canonical ingredient code, {@code null} when the line is not matched
 * @param name           canonical name in the requested locale, or the source name when not matched
 * @param unit           unit code (G, TBSP, CUP, PIECE...), localized by the client
 * @param grams          weight, {@code null} when it cannot be derived
 * @param staple         usually available at home (salt, spices, oil)
 */
public record RecipeIngredientView(
        String ingredientCode,
        String name,
        BigDecimal quantity,
        String unit,
        BigDecimal grams,
        boolean toTaste,
        boolean staple,
        String originalText
) {
}
