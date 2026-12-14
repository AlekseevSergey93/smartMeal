package org.smart.meal.shopping.domain;

import org.smart.meal.catalog.BaseUnit;
import org.smart.meal.catalog.IngredientMeasure;
import org.smart.meal.shopping.ShoppingUnit;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Optional;

/**
 * Amount in the unit people buy it in: pieces for countable ingredients with a known piece weight
 * («яйца 14 шт»), millilitres / litres for liquids, grams / kilograms otherwise («курица 3 кг»).
 * <p>
 * Amounts are rounded <b>up</b>, so the list never asks for less than the menu needs: pieces to a whole
 * piece; below 100 g (ml) to 1, below 1000 to 10, from 1000 — to 0.1 kg (l).
 */
public record ConvenientQuantity(BigDecimal value, ShoppingUnit unit) {

    private static final BigDecimal THOUSAND = BigDecimal.valueOf(1000);
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final BigDecimal TEN = BigDecimal.TEN;

    /**
     * @param grams   total weight; empty result when it is unknown or zero (a pinch)
     * @param measure the canonical ingredient, {@code null} for a line not matched with one (shown in grams)
     */
    public static Optional<ConvenientQuantity> of(BigDecimal grams, IngredientMeasure measure) {
        if (grams == null || grams.signum() <= 0) {
            return Optional.empty();
        }
        if (measure != null && measure.baseUnit() == BaseUnit.PCS
                && measure.gramsPerPiece() != null && measure.gramsPerPiece().signum() > 0) {
            return Optional.of(new ConvenientQuantity(grams.divide(measure.gramsPerPiece(), 0, RoundingMode.CEILING),
                    ShoppingUnit.PCS));
        }
        if (measure != null && measure.baseUnit() == BaseUnit.ML) {
            BigDecimal density = measure.densityGPerMl() != null && measure.densityGPerMl().signum() > 0
                    ? measure.densityGPerMl() : BigDecimal.ONE;
            return Optional.of(metric(grams.divide(density, 6, RoundingMode.HALF_UP), ShoppingUnit.ML, ShoppingUnit.L));
        }
        return Optional.of(metric(grams, ShoppingUnit.G, ShoppingUnit.KG));
    }

    private static ConvenientQuantity metric(BigDecimal amount, ShoppingUnit small, ShoppingUnit large) {
        BigDecimal rounded = amount.compareTo(HUNDRED) < 0
                ? amount.setScale(0, RoundingMode.CEILING)
                : amount.divide(TEN, 0, RoundingMode.CEILING).multiply(TEN);
        if (rounded.compareTo(THOUSAND) < 0) {
            return new ConvenientQuantity(rounded, small);
        }
        BigDecimal value = amount.divide(THOUSAND, 1, RoundingMode.CEILING);
        if (value.remainder(BigDecimal.ONE).signum() == 0) {
            value = value.setScale(0, RoundingMode.UNNECESSARY);
        }
        return new ConvenientQuantity(value, large);
    }
}
