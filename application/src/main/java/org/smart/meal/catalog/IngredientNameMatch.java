package org.smart.meal.catalog;

/**
 * A canonical ingredient found in a free text by its name or alias.
 *
 * @param coverage share of the significant words of the text covered by the matched name or alias
 *                 (1 — the text is exactly the name); a measure of how specific the match is
 */
public record IngredientNameMatch(IngredientRef ingredient, double coverage) {
}
