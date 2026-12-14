package org.smart.meal.pricing.cost;

import org.junit.jupiter.api.Test;
import org.smart.meal.catalog.BaseUnit;
import org.smart.meal.catalog.IngredientCategory;
import org.smart.meal.catalog.IngredientMeasure;
import org.smart.meal.pricing.domain.Pack;
import org.smart.meal.pricing.domain.PackUnit;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class IngredientPriceCalculatorTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 14);

    private static final IngredientMeasure CHEESE = measure("feta", BaseUnit.G, null, null);
    private static final IngredientMeasure MILK = measure("milk", BaseUnit.ML, null, "1.03");
    private static final IngredientMeasure OIL = measure("olive_oil", BaseUnit.ML, null, null);
    private static final IngredientMeasure EGG = measure("egg", BaseUnit.PCS, "50", null);
    private static final IngredientMeasure AVOCADO = measure("avocado", BaseUnit.PCS, null, null);
    private static final Map<UUID, IngredientMeasure> MEASURES = Stream.of(CHEESE, MILK, OIL, EGG, AVOCADO)
            .collect(Collectors.toMap(IngredientMeasure::id, Function.identity()));

    @Test
    void averagesEffectivePricePerGramOverProducts() {
        Map<UUID, BigDecimal> prices = IngredientPriceCalculator.pricePerGram(List.of(
                product(CHEESE, "500", PackUnit.G, "5.00", null, null),
                // 1 kg on promotion: 8.00 instead of 12.00 → 0.008 €/g
                product(CHEESE, "1000", PackUnit.G, "12.00", "8.00", TODAY.plusDays(1))), MEASURES, TODAY);

        assertThat(prices.get(CHEESE.id())).isEqualByComparingTo("0.009");
    }

    @Test
    void expiredPromotionIsNotUsed() {
        Map<UUID, BigDecimal> prices = IngredientPriceCalculator.pricePerGram(List.of(
                product(CHEESE, "1000", PackUnit.G, "12.00", "8.00", TODAY.minusDays(1))), MEASURES, TODAY);

        assertThat(prices.get(CHEESE.id())).isEqualByComparingTo("0.012");
    }

    @Test
    void volumeIsConvertedWithTheDensity() {
        Map<UUID, BigDecimal> prices = IngredientPriceCalculator.pricePerGram(List.of(
                product(MILK, "1000", PackUnit.ML, "1.03", null, null),
                product(OIL, "500", PackUnit.ML, "5.00", null, null)), MEASURES, TODAY);

        assertThat(prices.get(MILK.id())).isEqualByComparingTo("0.001");
        // density unknown → 1 g/ml
        assertThat(prices.get(OIL.id())).isEqualByComparingTo("0.01");
    }

    @Test
    void piecesAreConvertedWithThePieceWeight() {
        Map<UUID, BigDecimal> prices = IngredientPriceCalculator.pricePerGram(List.of(
                product(EGG, "6", PackUnit.PCS, "3.00", null, null)), MEASURES, TODAY);

        assertThat(prices.get(EGG.id())).isEqualByComparingTo("0.01");
    }

    @Test
    void productsThatCannotBeConvertedAreSkipped() {
        UUID unknownIngredient = UUID.randomUUID();
        Map<UUID, BigDecimal> prices = IngredientPriceCalculator.pricePerGram(List.of(
                product(AVOCADO, "2", PackUnit.PCS, "2.00", null, null),       // no piece weight
                new PricedProduct(CHEESE.id(), null, new BigDecimal("3.00"), null, null), // no pack
                product(CHEESE, "200", PackUnit.G, "2.00", null, null),
                new PricedProduct(unknownIngredient, Pack.of("100", PackUnit.G), BigDecimal.ONE, null, null)),
                MEASURES, TODAY);

        assertThat(prices).containsOnlyKeys(CHEESE.id());
        assertThat(prices.get(CHEESE.id())).isEqualByComparingTo("0.01");
    }

    private static PricedProduct product(IngredientMeasure ingredient, String qty, PackUnit unit, String regular,
                                         String promo, LocalDate promoUntil) {
        return new PricedProduct(ingredient.id(), Pack.of(qty, unit), new BigDecimal(regular),
                promo == null ? null : new BigDecimal(promo), promoUntil);
    }

    private static IngredientMeasure measure(String code, BaseUnit unit, String gramsPerPiece, String density) {
        return new IngredientMeasure(UUID.randomUUID(), code, code, IngredientCategory.values()[0], unit,
                gramsPerPiece == null ? null : new BigDecimal(gramsPerPiece),
                density == null ? null : new BigDecimal(density), false);
    }
}
