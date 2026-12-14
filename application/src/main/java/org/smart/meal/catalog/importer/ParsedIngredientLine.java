package org.smart.meal.catalog.importer;

import org.smart.meal.catalog.domain.MeasureUnit;

import java.math.BigDecimal;

/**
 * Result of parsing one ingredient line of a recipe.
 *
 * @param name     ingredient name without amount and unit
 * @param quantity amount for the whole recipe; {@code null} when not specified
 * @param unit     unit of the amount; {@code null} when the amount has an unrecognized unit
 *                 or no amount is given
 * @param toTaste  "to taste" / "по вкусу" and similar: counted as 0 g
 */
public record ParsedIngredientLine(
        String originalText,
        String name,
        BigDecimal quantity,
        MeasureUnit unit,
        boolean toTaste
) {
}
