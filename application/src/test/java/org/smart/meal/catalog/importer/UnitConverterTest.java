package org.smart.meal.catalog.importer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.smart.meal.catalog.BaseUnit;
import org.smart.meal.catalog.domain.Ingredient;
import org.smart.meal.catalog.IngredientCategory;
import org.smart.meal.catalog.domain.MeasureUnit;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class UnitConverterTest {

    private static final Ingredient FLOUR = new Ingredient("flour", IngredientCategory.GRAIN, BaseUnit.G)
            .withPhysics(null, new BigDecimal("0.53"));
    private static final Ingredient MILK = new Ingredient("milk", IngredientCategory.DAIRY, BaseUnit.ML);
    private static final Ingredient EGG = new Ingredient("egg", IngredientCategory.OTHER, BaseUnit.PCS)
            .withPhysics(new BigDecimal("50"), null);
    private static final Ingredient CHEESE = new Ingredient("cheese", IngredientCategory.DAIRY, BaseUnit.G);
    private static final Ingredient BREAD = new Ingredient("bread", IngredientCategory.GRAIN, BaseUnit.G)
            .withPhysics(new BigDecimal("30"), null)
            .withUnitWeight(MeasureUnit.PIECE, new BigDecimal("80"));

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

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            Французский багет | Несколько ломтиков багета нарезать кубиками.
            Французский багет | В каждую тарелку положить по ломтику хлеба.
            Французский багет | Положить по паре ломтиков подсушенного на огне французского багета.
            Французский багет | Взять 2 ломтика багета.
            Французский багет | Порежьте багет на кубики, чтобы получилось по объему два стакана.
            Французский багет | Взять мини-багет.
            Французский багет | Использовать багет весом 100 г.
            Батон             | Аккуратно вынуть мякиш из половинок батона.
            Чиабатта          | Из небольшой чиабатты получилось 12 ломтей.
            Чиабатта          | Одну булочку разрезать вдоль.
            Пшеничные тортильи| Использовать лепёшки диаметром 30 см.
            """)
    void ambiguousBreadAmountsKeepDictionaryWeightEvenWhenClueIsInALaterStep(String name, String clue) {
        var line = new ParsedIngredientLine(name, name, BigDecimal.ONE, MeasureUnit.PIECE, false);
        assertThat(UnitConverter.recipeGrams(line, BREAD, 4, List.of("Подготовить ингредиенты.", clue))
                .orElseThrow()).isEqualByComparingTo("80");
    }

    @Test
    void recipeWeightRequiresAnExactNameAndAMatchedBreadPiece() {
        var line = new ParsedIngredientLine("ФРАНЦУЗСКИЙ БАГЕТ, 2 шт", "ФРАНЦУЗСКИЙ БАГЕТ",
                BigDecimal.TWO, MeasureUnit.PIECE, false);
        assertThat(UnitConverter.recipeGrams(line, BREAD, 4, List.of()).orElseThrow()).isEqualByComparingTo("500");
        assertThat(UnitConverter.recipeGrams(line, null, 4, List.of())).isEmpty();
        assertThat(UnitConverter.recipeGrams(line, EGG, 4, List.of()).orElseThrow()).isEqualByComparingTo("100");
        var mini = new ParsedIngredientLine("Мини-чиабатта, 1 шт", "Мини-чиабатта",
                BigDecimal.ONE, MeasureUnit.PIECE, false);
        assertThat(UnitConverter.recipeGrams(mini, BREAD, 4, List.of()).orElseThrow()).isEqualByComparingTo("80");
        var optional = new ParsedIngredientLine("Батон, по вкусу", "Батон", null, MeasureUnit.PIECE, true);
        assertThat(UnitConverter.recipeGrams(optional, BREAD, 4, List.of())).isEmpty();
        assertThat(grams("1", MeasureUnit.PIECE, BREAD)).isEqualByComparingTo("80");
    }

    @Test
    void keepsTheWholeLoafOnlyWhenTheRemovedCrumbGoesBackIntoTheFilling() {
        var line = new ParsedIngredientLine("Нарезной батон, 1 штука", "Нарезной батон",
                BigDecimal.ONE, MeasureUnit.PIECE, false);
        var remove = "Выньте мякиш из половинок.";
        var mix = "В миску с мякишем добавить сыр.";
        var fill = "Этой смесью заполните половинку батона.";
        assertThat(UnitConverter.recipeGrams(line, BREAD, 12, List.of(remove, mix, fill)))
                .hasValueSatisfying(g -> assertThat(g).isEqualByComparingTo("400"));
        assertThat(UnitConverter.recipeGrams(line, BREAD, 12, List.of(remove, fill)))
                .hasValueSatisfying(g -> assertThat(g).isEqualByComparingTo("80"));
    }

    @Test
    void conflictingSizesAndUnmatchedLinesDoNotGetEstimatedRecipeMeasures() {
        var flour = new ParsedIngredientLine("Пшеничная мука, 1 стакан", "Пшеничная мука",
                BigDecimal.ONE, MeasureUnit.GLASS, false);
        var steps = List.of("Объем стакана 250 мл.", "Стакан муки (200 мл).");
        assertThat(UnitConverter.recipeGrams(flour, FLOUR, 4, steps))
                .hasValueSatisfying(g -> assertThat(g).isEqualByComparingTo("106"));
        assertThat(UnitConverter.recipeGrams(flour, null, 4, List.of())).isEmpty();
        assertThat(UnitConverter.recipeGrams(flour, MILK, 4, List.of()))
                .hasValueSatisfying(g -> assertThat(g).isEqualByComparingTo("200"));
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
