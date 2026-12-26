package org.smart.meal.catalog.importer;

import org.smart.meal.catalog.BaseUnit;
import org.smart.meal.catalog.domain.Ingredient;
import org.smart.meal.catalog.domain.MeasureUnit;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Optional;

/**
 * Converts an amount of an ingredient to grams (see {@link MeasureUnit} for the conversion table).
 * The ingredient's own weight of the unit (garlic head, can of beans) comes first. Otherwise volumes use the
 * ingredient density (1 g/ml for liquids without explicit density), pieces use the ingredient weight of
 * one piece. Returns empty when the weight cannot be derived.
 */
public final class UnitConverter {

    private UnitConverter() {
    }

    /** A recipe can identify the specific product and measure behind a shared shopping ingredient. */
    static Optional<BigDecimal> recipeGrams(ParsedIngredientLine line, Ingredient ingredient,
                                             int servings, List<String> steps) {
        if (ingredient != null && line.unit() != null
                && line.quantity() != null && line.quantity().signum() > 0 && !line.toTaste()) {
            BigDecimal weight = RecipeUnitWeights.grams(line, ingredient.getCode(), servings, steps);
            if (weight != null) {
                return Optional.of(line.quantity().multiply(weight).setScale(2, RoundingMode.HALF_UP));
            }
        }
        return toGrams(line.quantity(), line.unit(), ingredient);
    }

    /**
     * @param ingredient matched canonical ingredient, or {@code null} when the line is not matched
     */
    public static Optional<BigDecimal> toGrams(BigDecimal quantity, MeasureUnit unit, Ingredient ingredient) {
        if (quantity == null || unit == null) {
            return Optional.empty();
        }
        BigDecimal unitWeight = ingredient == null ? null : ingredient.gramsPerUnit(unit);
        if (unitWeight != null) {
            return Optional.of(quantity.multiply(unitWeight).setScale(2, RoundingMode.HALF_UP));
        }
        BigDecimal grams = switch (unit.kind()) {
            case MASS, FIXED -> quantity.multiply(unit.factor());
            case ZERO -> BigDecimal.ZERO;
            case VOLUME -> {
                BigDecimal density = density(ingredient);
                yield density == null ? null : quantity.multiply(unit.factor()).multiply(density);
            }
            case COUNT -> ingredient == null || ingredient.getGramsPerPiece() == null
                    ? null
                    : quantity.multiply(ingredient.getGramsPerPiece());
            case UNKNOWN -> null;
        };
        return Optional.ofNullable(grams).map(g -> g.setScale(2, RoundingMode.HALF_UP));
    }

    private static BigDecimal density(Ingredient ingredient) {
        if (ingredient == null) {
            return null;
        }
        if (ingredient.getDensityGPerMl() != null) {
            return ingredient.getDensityGPerMl();
        }
        return ingredient.getBaseUnit() == BaseUnit.ML ? BigDecimal.ONE : null;
    }
}
