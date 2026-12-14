package org.smart.meal.catalog;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Canonical ingredient with what is needed to show an amount in its natural unit.
 *
 * @param name          name in the requested locale
 * @param gramsPerPiece weight of one piece, {@code null} when unknown
 * @param densityGPerMl density, {@code null} when unknown (liquids are then counted as 1 g/ml)
 */
public record IngredientMeasure(
        UUID id,
        String code,
        String name,
        IngredientCategory category,
        BaseUnit baseUnit,
        BigDecimal gramsPerPiece,
        BigDecimal densityGPerMl,
        boolean staple
) {
}
