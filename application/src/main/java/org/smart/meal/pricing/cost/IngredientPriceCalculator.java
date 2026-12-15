package org.smart.meal.pricing.cost;

import org.smart.meal.catalog.IngredientMeasure;

import org.smart.meal.pricing.domain.EffectivePrice;
import org.smart.meal.pricing.domain.Pack;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Average effective price of a gram of an ingredient over its products in all stores. The pack is converted
 * to grams: ml × density (1 g/ml when unknown), pieces × weight of a piece; products whose pack cannot be
 * converted (no pack, pieces of an ingredient without a piece weight) are skipped.
 */
public final class IngredientPriceCalculator {

    /** Prices per gram are small (0.0012 €/g): enough digits to keep cents exact for kilograms. */
    private static final int SCALE = 10;

    private IngredientPriceCalculator() {
    }

    /** EUR per gram by ingredient id; ingredients without a convertible product are absent. */
    public static Map<UUID, BigDecimal> pricePerGram(Collection<PricedProduct> products,
                                                     Map<UUID, IngredientMeasure> measures, LocalDate today) {
        Map<UUID, List<BigDecimal>> prices = new HashMap<>();
        for (PricedProduct product : products) {
            IngredientMeasure measure = measures.get(product.ingredientId());
            BigDecimal grams = measure == null ? null : packGrams(product.pack(), measure);
            if (grams == null || grams.signum() <= 0) {
                continue;
            }
            BigDecimal price = EffectivePrice.of(product.regularPrice(), product.promoPrice(), product.promoUntil(), today);
            prices.computeIfAbsent(product.ingredientId(), id -> new ArrayList<>())
                    .add(price.divide(grams, SCALE, RoundingMode.HALF_UP));
        }
        Map<UUID, BigDecimal> average = new HashMap<>();
        prices.forEach((ingredient, perGram) -> average.put(ingredient,
                perGram.stream().reduce(BigDecimal.ZERO, BigDecimal::add)
                        .divide(BigDecimal.valueOf(perGram.size()), SCALE, RoundingMode.HALF_UP)));
        return average;
    }

    /**
     * Weight of a pack in grams: ml × density (1 g/ml when unknown), pieces × weight of a piece;
     * {@code null} when there is no pack or the pieces of the ingredient have no known weight.
     */
    public static BigDecimal packGrams(Pack pack, IngredientMeasure measure) {
        if (pack == null) {
            return null;
        }
        return switch (pack.unit()) {
            case G -> pack.qty();
            case ML -> pack.qty().multiply(measure.densityGPerMl() == null ? BigDecimal.ONE : measure.densityGPerMl());
            case PCS -> measure.gramsPerPiece() == null ? null : pack.qty().multiply(measure.gramsPerPiece());
        };
    }
}
