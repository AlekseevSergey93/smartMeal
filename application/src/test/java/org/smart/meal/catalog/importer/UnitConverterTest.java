package org.smart.meal.catalog.importer;

import org.junit.jupiter.api.Test;
import org.smart.meal.catalog.BaseUnit;
import org.smart.meal.catalog.domain.Ingredient;
import org.smart.meal.catalog.IngredientCategory;
import org.smart.meal.catalog.domain.MeasureUnit;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class UnitConverterTest {

    private static final Ingredient FLOUR = new Ingredient("flour", IngredientCategory.GRAIN, BaseUnit.G)
            .withPhysics(null, new BigDecimal("0.53"));
    private static final Ingredient MILK = new Ingredient("milk", IngredientCategory.DAIRY, BaseUnit.ML);
    private static final Ingredient EGG = new Ingredient("egg", IngredientCategory.OTHER, BaseUnit.PCS)
            .withPhysics(new BigDecimal("50"), null);
    private static final Ingredient CHEESE = new Ingredient("cheese", IngredientCategory.DAIRY, BaseUnit.G);

    @Test
    void convertsMassUnits() {
        assertThat(grams("40", MeasureUnit.G, null)).isEqualByComparingTo("40");
        assertThat(grams("1.5", MeasureUnit.KG, null)).isEqualByComparingTo("1500");
        assertThat(grams("8", MeasureUnit.OZ, null)).isEqualByComparingTo("226.80");
        assertThat(grams("1", MeasureUnit.LB, null)).isEqualByComparingTo("453.60");
    }

    @Test
    void convertsVolumeWithIngredientDensity() {
        // 1 cup = 240 ml × 0.53 g/ml
        assertThat(grams("1", MeasureUnit.CUP, FLOUR)).isEqualByComparingTo("127.20");
        // Russian glass = 200 ml
        assertThat(grams("1", MeasureUnit.GLASS, FLOUR)).isEqualByComparingTo("106.00");
        assertThat(grams("2", MeasureUnit.TBSP, FLOUR)).isEqualByComparingTo("15.90");
    }

    @Test
    void liquidsWithoutDensityUseOneGramPerMillilitre() {
        assertThat(grams("0.5", MeasureUnit.L, MILK)).isEqualByComparingTo("500");
        assertThat(grams("1", MeasureUnit.TSP, MILK)).isEqualByComparingTo("5");
    }

    @Test
    void volumeOfSolidWithoutDensityIsUnknown() {
        assertThat(UnitConverter.toGrams(BigDecimal.ONE, MeasureUnit.CUP, CHEESE)).isEmpty();
        assertThat(UnitConverter.toGrams(BigDecimal.ONE, MeasureUnit.CUP, null)).isEmpty();
    }

    @Test
    void piecesUseWeightOfOnePiece() {
        assertThat(grams("3", MeasureUnit.PIECE, EGG)).isEqualByComparingTo("150");
        assertThat(UnitConverter.toGrams(BigDecimal.ONE, MeasureUnit.PIECE, CHEESE)).isEmpty();
    }

    @Test
    void headIsOnePieceUnlessIngredientDefinesItsOwnWeight() {
        Ingredient onion = new Ingredient("onion", IngredientCategory.VEGETABLE, BaseUnit.G)
                .withPhysics(new BigDecimal("110"), null);
        Ingredient garlic = new Ingredient("garlic", IngredientCategory.VEGETABLE, BaseUnit.G)
                .withPhysics(new BigDecimal("5"), null)
                .withUnitWeight(MeasureUnit.HEAD, new BigDecimal("45"));

        assertThat(grams("2", MeasureUnit.HEAD, onion)).isEqualByComparingTo("220");
        assertThat(grams("2", MeasureUnit.HEAD, garlic)).isEqualByComparingTo("90");
        assertThat(grams("2", MeasureUnit.CLOVE, garlic)).isEqualByComparingTo("10");
    }

    @Test
    void ingredientUnitWeightAppliesToContainersAndStalksAndOverridesGeneralRule() {
        Ingredient beans = new Ingredient("beans", IngredientCategory.OTHER, BaseUnit.G)
                .withUnitWeight(MeasureUnit.CAN, new BigDecimal("240"));
        Ingredient celery = new Ingredient("celery", IngredientCategory.VEGETABLE, BaseUnit.G)
                .withPhysics(new BigDecimal("300"), null)
                .withUnitWeight(MeasureUnit.STALK, new BigDecimal("40"));
        Ingredient dill = new Ingredient("dill", IngredientCategory.SPICE, BaseUnit.G)
                .withUnitWeight(MeasureUnit.BUNCH, new BigDecimal("20"));

        assertThat(grams("1.5", MeasureUnit.CAN, beans)).isEqualByComparingTo("360");
        assertThat(grams("2", MeasureUnit.STALK, celery)).isEqualByComparingTo("80");
        assertThat(grams("1", MeasureUnit.BUNCH, dill)).isEqualByComparingTo("20");
        assertThat(UnitConverter.toGrams(BigDecimal.ONE, MeasureUnit.STALK, CHEESE))
                .as("a stalk has no general weight").isEmpty();
    }

    @Test
    void pinchIsZeroAndContainersAreUnknown() {
        assertThat(grams("1", MeasureUnit.PINCH, null)).isEqualByComparingTo("0");
        assertThat(UnitConverter.toGrams(BigDecimal.ONE, MeasureUnit.CAN, CHEESE)).isEmpty();
        assertThat(UnitConverter.toGrams(BigDecimal.ONE, null, CHEESE)).isEmpty();
        assertThat(UnitConverter.toGrams(null, MeasureUnit.G, CHEESE)).isEmpty();
    }

    @Test
    void herbsBunchHasFixedWeight() {
        assertThat(grams("2", MeasureUnit.BUNCH, null)).isEqualByComparingTo("60");
    }

    private static BigDecimal grams(String quantity, MeasureUnit unit, Ingredient ingredient) {
        return UnitConverter.toGrams(new BigDecimal(quantity), unit, ingredient).orElseThrow();
    }
}
