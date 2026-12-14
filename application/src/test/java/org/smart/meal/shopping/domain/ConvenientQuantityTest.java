package org.smart.meal.shopping.domain;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;
import org.smart.meal.catalog.BaseUnit;
import org.smart.meal.catalog.IngredientCategory;
import org.smart.meal.catalog.IngredientMeasure;
import org.smart.meal.shopping.ShoppingUnit;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ConvenientQuantityTest {

    private static final IngredientMeasure CHICKEN = measure(BaseUnit.G, "200", null);
    private static final IngredientMeasure EGG = measure(BaseUnit.PCS, "50", null);
    private static final IngredientMeasure OLIVE_OIL = measure(BaseUnit.ML, null, "0.910");
    private static final IngredientMeasure MILK_NO_DENSITY = measure(BaseUnit.ML, null, null);

    @ParameterizedTest
    @CsvSource({
            "2950,    3,   KG",   // «курица 3 кг»: kilograms rounded up to 0.1
            "3000,    3,   KG",
            "1210,    1.3, KG",
            "996,     1,   KG",   // 1000 g after rounding to 10 g → kilograms
            "575,     580, G",    // 100..1000 g: up to 10 g
            "99.2,    100, G",    // below 100 g: up to 1 g
            "2.4,     3,   G",
            "0.01,    1,   G"})
    void massInGramsOrKilograms(String grams, String value, ShoppingUnit unit) {
        assertQuantity(ConvenientQuantity.of(new BigDecimal(grams), CHICKEN).orElseThrow(), value, unit);
    }

    @ParameterizedTest
    @CsvSource({
            "700, 14", // «яйца 14 шт»
            "701, 15", // never less than needed
            "25,  1"})
    void countableIngredientInPieces(String grams, String pieces) {
        assertQuantity(ConvenientQuantity.of(new BigDecimal(grams), EGG).orElseThrow(), pieces, ShoppingUnit.PCS);
    }

    @Test
    void liquidsInMillilitresOrLitresByDensity() {
        assertQuantity(ConvenientQuantity.of(new BigDecimal("22.5"), OLIVE_OIL).orElseThrow(), "25", ShoppingUnit.ML);
        assertQuantity(ConvenientQuantity.of(new BigDecimal("1365"), OLIVE_OIL).orElseThrow(), "1.5", ShoppingUnit.L);
        assertQuantity(ConvenientQuantity.of(new BigDecimal("2000"), MILK_NO_DENSITY).orElseThrow(), "2",
                ShoppingUnit.L);
    }

    @Test
    void piecesWithoutPieceWeightAndUnmatchedLinesInGrams() {
        assertQuantity(ConvenientQuantity.of(new BigDecimal("120"), measure(BaseUnit.PCS, null, null)).orElseThrow(),
                "120", ShoppingUnit.G);
        assertQuantity(ConvenientQuantity.of(new BigDecimal("45"), null).orElseThrow(), "45", ShoppingUnit.G);
    }

    @Test
    void unknownOrZeroAmountHasNoQuantity() {
        assertThat(ConvenientQuantity.of(null, CHICKEN)).isEmpty();
        assertThat(ConvenientQuantity.of(BigDecimal.ZERO, CHICKEN)).as("a pinch").isEmpty();
    }

    private static void assertQuantity(ConvenientQuantity quantity, String value, ShoppingUnit unit) {
        assertThat(quantity.unit()).isEqualTo(unit);
        assertThat(quantity.value()).isEqualByComparingTo(value);
        assertThat(quantity.value().toString()).as("no exponent in JSON").doesNotContain("E");
    }

    private static IngredientMeasure measure(BaseUnit unit, String gramsPerPiece, String density) {
        return new IngredientMeasure(UUID.randomUUID(), "test", "Test", IngredientCategory.OTHER, unit,
                gramsPerPiece == null ? null : new BigDecimal(gramsPerPiece),
                density == null ? null : new BigDecimal(density), false);
    }
}
