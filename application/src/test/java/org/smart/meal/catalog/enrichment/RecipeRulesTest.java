package org.smart.meal.catalog.enrichment;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.smart.meal.catalog.Allergen;
import org.smart.meal.catalog.Cuisine;
import org.smart.meal.catalog.Difficulty;
import org.smart.meal.catalog.MealCategory;
import org.smart.meal.catalog.RecipeSource;
import org.smart.meal.catalog.RecipeStatus;
import org.smart.meal.catalog.Tag;
import org.smart.meal.catalog.BaseUnit;
import org.smart.meal.catalog.domain.Diet;
import org.smart.meal.catalog.domain.Ingredient;
import org.smart.meal.catalog.IngredientCategory;
import org.smart.meal.catalog.domain.MeasureUnit;
import org.smart.meal.catalog.domain.Recipe;
import org.smart.meal.catalog.domain.RecipeContent;
import org.smart.meal.catalog.domain.RecipeIngredient;
import org.smart.meal.i18n.AppLocale;
import org.smart.meal.nutrition.FoodNutrients;
import org.smart.meal.nutrition.NutritionFacts;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class RecipeRulesTest {

    private final CatalogRulesProperties properties = new CatalogRulesProperties(
            bd(0.25), BigDecimal.TEN, bd(0.25), bd(0.20), 30);
    private final RecipeRules rules = new RecipeRules(properties);
    private final RecipeRecalculator calculator = new RecipeRecalculator(properties, null, null, null);

    private final Ingredient egg = ingredient("egg", Diet.VEGETARIAN, Set.of(Allergen.EGGS), facts(143, 12.6, 9.5, 0.7));
    private final Ingredient tomato = ingredient("tomato", Diet.VEGAN, Set.of(), facts(18, 0.9, 0.2, 3.9));
    private final Ingredient chicken = ingredient("chicken_breast", Diet.NON_VEGETARIAN, Set.of(), facts(106, 22.5, 1.9, 0));
    private final Ingredient flour = ingredient("flour", Diet.VEGAN, Set.of(Allergen.GLUTEN), facts(364, 10.3, 1, 76.3));
    private final Ingredient salt = ingredient("salt", Diet.VEGAN, Set.of(), facts(0, 0, 0, 0));

    @Test
    void calculatesNutritionPerPortionFromGramsAndNutrientsPer100g() {
        List<RecipeIngredient> lines = List.of(
                line(egg, "100"),   // 143 kcal
                line(tomato, "50"), // 9 kcal
                toTaste(salt));

        NutritionFacts portion = RecipeNutritionCalculator.perPortion(lines, byId(egg, tomato, salt)).orElseThrow();

        assertThat(portion.kcal()).isEqualByComparingTo("152");
        assertThat(portion.protein()).isEqualByComparingTo("13.05");
        assertThat(portion.carbs()).isEqualByComparingTo("2.65");
    }

    @Test
    void nutritionIsUnknownWhenALineHasNoWeightOrIsNotMatched() {
        RecipeIngredient unknownWeight = new RecipeIngredient(tomato.getId(), "tomato", BigDecimal.ONE, MeasureUnit.CAN,
                null, false, "1 can tomatoes");
        RecipeIngredient unmatched = new RecipeIngredient(null, "mystery", new BigDecimal("10"), MeasureUnit.G,
                new BigDecimal("10"), false, "10 g mystery");

        assertThat(RecipeNutritionCalculator.perPortion(List.of(line(egg, "100"), unknownWeight), byId(egg, tomato))).isEmpty();
        assertThat(RecipeNutritionCalculator.perPortion(List.of(line(egg, "100"), unmatched), byId(egg))).isEmpty();
    }

    @Test
    void computesDietAndNutritionTags() {
        Recipe omelet = recipe(MealCategory.BREAKFAST, 15, null, "Полезный завтрак");
        NutritionFacts portion = new NutritionFacts(bd(200), bd(20), bd(12), bd(4), bd(1), bd(1), bd(1));

        Set<Tag> tags = rules.tags(omelet, List.of(egg, tomato), true, portion);

        assertThat(tags).containsExactlyInAnyOrder(
                Tag.VEGETARIAN, Tag.GLUTEN_FREE, Tag.QUICK, Tag.HEALTHY, Tag.KETO, Tag.HIGH_PROTEIN, Tag.LOW_CARB);
    }

    @Test
    void dietTagsRequireAllLinesMatched() {
        Recipe recipe = recipe(MealCategory.MAIN, 60, null, null);

        assertThat(rules.tags(recipe, List.of(tomato), false, null)).isEmpty();
        assertThat(rules.tags(recipe, List.of(tomato), true, null)).containsExactlyInAnyOrder(
                Tag.VEGAN, Tag.VEGETARIAN, Tag.GLUTEN_FREE);
        assertThat(rules.tags(recipe, List.of(chicken, flour), true, null)).isEmpty();
    }

    @Test
    void allergensAreUnionOfIngredientAllergens() {
        assertThat(RecipeRules.allergens(List.of(egg, flour, tomato))).containsExactlyInAnyOrder(Allergen.EGGS, Allergen.GLUTEN);
    }

    @Test
    void statusDependsOnCompletenessAndKcalDeviation() {
        NutritionFacts portion = new NutritionFacts(bd(240), bd(20), bd(12), bd(4), bd(1), bd(1), bd(1));

        // |240 - 300| / 300 = 20% <= 25%
        assertThat(rules.status(recipe(MealCategory.MAIN, 30, bd(300), null), true, portion)).isEqualTo(RecipeStatus.ACTIVE);
        // |240 - 400| / 400 = 40% > 25%
        assertThat(rules.status(recipe(MealCategory.MAIN, 30, bd(400), null), true, portion)).isEqualTo(RecipeStatus.NEEDS_REVIEW);
        // no source kcal: nothing to compare with
        assertThat(rules.status(recipe(MealCategory.MAIN, 30, null, null), true, portion)).isEqualTo(RecipeStatus.ACTIVE);
        // incomplete data
        assertThat(rules.status(recipe(MealCategory.MAIN, 30, bd(300), null), false, portion)).isEqualTo(RecipeStatus.IMPORTED);
        assertThat(rules.status(recipe(MealCategory.MAIN, 30, bd(300), null), true, null)).isEqualTo(RecipeStatus.IMPORTED);
        assertThat(rules.status(recipe(null, 30, bd(300), null), true, portion)).isEqualTo(RecipeStatus.IMPORTED);
    }

    @Test
    void replacesAllMacrosAndTagsFromUsdaWithoutChangingTheSourceOrManualIngredient() {
        var pork = ingredient("pork", Diet.NON_VEGETARIAN, Set.of(), facts(236, 10, 20, 0));
        var recipe = recipe(MealCategory.MAIN, 30, bd(128), null);
        recipe.replaceIngredients(List.of(new RecipeIngredient(pork.getId(), "Свиная вырезка", bd(100),
                MeasureUnit.G, bd(100), false, "Свиная вырезка, 100 г"), toTaste(salt)));
        for (int pass = 0; pass < 2; pass++) {
            calculator.recalculate(recipe, byId(pork, salt));
            assertThat(recipe.isUsdaRecalculated()).isTrue();
            assertThat(recipe.getStatus()).isEqualTo(RecipeStatus.ACTIVE);
            assertThat(recipe.getSourceKcal()).isEqualByComparingTo("128");
            assertThat(recipe.getKcalPortion()).isEqualByComparingTo("120");
            assertThat(recipe.getProteinPortion()).isEqualByComparingTo("20.65");
            assertThat(recipe.getFatPortion()).isEqualByComparingTo("3.53");
            assertThat(recipe.getCarbsPortion()).isEqualByComparingTo("0");
            assertThat(recipe.getTags()).contains(Tag.HIGH_PROTEIN);
            assertThat(pork.nutritionPer100g().orElseThrow().kcal()).isEqualByComparingTo("236");
        }
        recipe.replaceIngredients(List.of(line(pork, "50")));
        calculator.recalculate(recipe, byId(pork));
        assertThat(recipe.isUsdaRecalculated()).isFalse();
        assertThat(recipe.getKcalPortion()).isEqualByComparingTo("118");
    }

    @ParameterizedTest
    @CsvSource({"75, false", "125, false", "74.999, true", "125.001, true"})
    void onlyStrictlyOverTheThresholdTriggersUsda(double kcal, boolean expected) {
        var recipe = recipe(MealCategory.MAIN, 30, bd(100), null);
        assertThat(rules.exceedsKcalDeviation(recipe, facts(kcal, 0, 0, 0))).isEqualTo(expected);
    }

    @Test
    void acceptsCompleteFdcPortionEvenIfSourceStillDisagreesAndNeverMixesInUnverifiedValues() {
        var cucumber = new Ingredient("cucumber", IngredientCategory.OTHER, BaseUnit.G);
        cucumber.applyFoodNutrients(new FoodNutrients("169225", "Cucumber", facts(12, 0.59, 0.16, 2.16)));
        var pastry = ingredient("puff_pastry", Diet.VEGETARIAN, Set.of(Allergen.GLUTEN), facts(558, 7, 38, 46));
        var recipe = recipe(MealCategory.MAIN, 30, bd(4000), null);
        recipe.replaceIngredients(List.of(line(cucumber, "100"), line(pastry, "50")));
        calculator.recalculate(recipe, byId(cucumber, pastry));
        assertThat(recipe.isUsdaRecalculated()).isTrue();
        assertThat(recipe.getStatus()).isEqualTo(RecipeStatus.ACTIVE);
        assertThat(recipe.getKcalPortion()).isEqualByComparingTo("287.50");
        assertThat(recipe.getProteinPortion()).isEqualByComparingTo("4.24");
        assertThat(recipe.getFatPortion()).isEqualByComparingTo("19.21");
        assertThat(recipe.getCarbsPortion()).isEqualByComparingTo("24.71");
        assertThat(recipe.getFiberPortion()).isEqualByComparingTo("0.75");
        assertThat(recipe.getAllergens()).contains(Allergen.GLUTEN);

        var unknown = ingredient("unknown", Diet.VEGAN, Set.of(), facts(100, 5, 6, 8));
        recipe.replaceIngredients(List.of(line(cucumber, "100"), line(pastry, "50"), line(unknown, "10")));
        calculator.recalculate(recipe, byId(cucumber, pastry, unknown));
        assertThat(recipe.isUsdaRecalculated()).isFalse();
        assertThat(recipe.getStatus()).isEqualTo(RecipeStatus.NEEDS_REVIEW);
        assertThat(recipe.getKcalPortion()).isEqualByComparingTo("301");
    }

    @Test
    void unresolvedChickpeasRequireReviewUntilPreparationIsKnown() {
        var unresolved = new Ingredient("chickpeas", IngredientCategory.VEGETABLE, BaseUnit.G);
        var recipe = recipe(MealCategory.MAIN, 30, bd(378), null);
        recipe.replaceIngredients(List.of(line(unresolved, "100")));
        calculator.recalculate(recipe, byId(unresolved));
        assertThat(recipe.getStatus()).isEqualTo(RecipeStatus.NEEDS_REVIEW);
        assertThat(recipe.portionNutrition()).isEmpty();
        var dry = new Ingredient("chickpeas_dry", IngredientCategory.VEGETABLE, BaseUnit.G);
        dry.applyFoodNutrients(new FoodNutrients("173756", "Dry chickpeas", facts(378, 20.47, 6.04, 62.95)));
        recipe.replaceIngredients(List.of(line(dry, "100")));
        calculator.recalculate(recipe, byId(dry));
        assertThat(recipe.getStatus()).isEqualTo(RecipeStatus.ACTIVE);
    }

    @Test
    void fishStockDoesNotAssignBrothNutrientsToFishBonesWithTheSameCode() {
        var fish = ingredient("fish_bones", Diet.NON_VEGETARIAN, Set.of(Allergen.FISH), facts(17, 2, 1, 0));
        var stock = new RecipeIngredient(fish.getId(), "Рыбный бульон", bd(200), MeasureUnit.G,
                bd(200), false, "Рыбный бульон, 200 г");
        var bones = new RecipeIngredient(fish.getId(), "Рыбные кости", bd(200), MeasureUnit.G,
                bd(200), false, "Рыбные кости, 200 г");
        assertThat(RecipeNutritionCalculator.usdaPerPortion(List.of(stock), byId(fish)).orElseThrow().kcal())
                .isEqualByComparingTo("32");
        assertThat(RecipeNutritionCalculator.usdaPerPortion(List.of(bones), byId(fish))).isEmpty();
    }

    @Test
    void usdaCannotValidateFryingOilOrImplausiblePortions() {
        var pastry = ingredient("puff_pastry", Diet.VEGETARIAN, Set.of(), facts(558, 7, 38, 46));
        var water = ingredient("water", Diet.VEGAN, Set.of(), NutritionFacts.ZERO);
        var oil = new RecipeIngredient(UUID.randomUUID(), "Масло для фритюра", null, null,
                BigDecimal.ZERO, true, "Масло для фритюра, по вкусу");
        var recipe = recipe(MealCategory.MAIN, 30, bd(100), null);
        for (var lines : List.of(List.of(line(pastry, "800")), List.of(line(pastry, "100"), line(water, "1000")),
                List.of(line(pastry, "0.3")), List.of(line(water, "100")), List.of(line(pastry, "100"), oil))) {
            recipe.replaceIngredients(lines);
            calculator.recalculate(recipe, byId(pastry, water));
            assertThat(recipe.getStatus()).isEqualTo(RecipeStatus.NEEDS_REVIEW);
        }
    }

    @Test
    void largeOilAmountsAreReviewedForMealsEvenWhenSpreadOverMultipleLines() {
        var oil = new Ingredient("olive_oil", IngredientCategory.OIL, BaseUnit.G);
        oil.applyFoodNutrients(new FoodNutrients("171413", "Olive oil", facts(884, 0, 100, 0)));
        for (var category : List.of(MealCategory.MAIN, MealCategory.SAUCE)) {
            var recipe = recipe(category, 30, bd(300), null);
            recipe.replaceIngredients(List.of(line(oil, "60"), line(oil, "40")));
            calculator.recalculate(recipe, byId(oil));
            assertThat(recipe.isUsdaRecalculated()).isTrue();
            assertThat(recipe.getStatus()).isEqualTo(category == MealCategory.MAIN
                    ? RecipeStatus.NEEDS_REVIEW : RecipeStatus.ACTIVE);
        }
    }

    @Test
    void onlyStandaloneMealsRequirePositiveCalculatedEnergy() {
        NutritionFacts zero = facts(0, 0, 0, 0);
        for (MealCategory category : MealCategory.values()) {
            var recipe = recipe(category, 30, BigDecimal.ZERO, null);
            assertThat(rules.status(recipe, true, zero)).as(category.name()).isEqualTo(
                    MealCategory.STANDALONE.contains(category) ? RecipeStatus.NEEDS_REVIEW : RecipeStatus.ACTIVE);
        }
        var main = recipe(MealCategory.MAIN, 10, BigDecimal.ZERO, null);
        assertThat(rules.status(main, true, facts(150, 5, 10, 10))).isEqualTo(RecipeStatus.ACTIVE);
        assertThat(rules.status(main, false, zero)).isEqualTo(RecipeStatus.IMPORTED);
    }

    @Test
    void unknownOilConsumptionRemainsOnReviewEvenAfterUsdaRecalculation() {
        var tempura = Recipe.imported("tempura", RecipeSource.EDA_RU,
                "https://eda.rambler.ru/recepty/zakuski/tempura-iz-bekona-po-japonski-25670", AppLocale.RU);
        tempura.applyContent(new RecipeContent("Темпура", null, 2, 20, Difficulty.EASY, Cuisine.OTHER,
                MealCategory.SNACK, null, bd(300), null, List.of(), List.of(), Set.of()));
        var oil = new RecipeIngredient(UUID.randomUUID(), "Растительное масло", null, null, BigDecimal.ZERO,
                true, "Растительное масло, по вкусу");
        tempura.replaceIngredients(List.of(oil));
        var portion = facts(300, 10, 15, 25);
        assertThat(rules.status(tempura, true, portion)).isEqualTo(RecipeStatus.NEEDS_REVIEW);
        assertThat(rules.usdaStatus(tempura, portion, Map.of())).isEqualTo(RecipeStatus.NEEDS_REVIEW);
        tempura.replaceIngredients(List.of(new RecipeIngredient(oil.getIngredientId(), "Растительное масло",
                bd(10), MeasureUnit.G, bd(5), false, "Растительное масло, 10 г")));
        assertThat(rules.status(tempura, true, portion)).isEqualTo(RecipeStatus.ACTIVE);
    }

    @Test
    void reviewedGapsRequireAllMissingLinesWithWeightAndAreScopedToOneSourceUrl() {
        var burger = Recipe.imported("burger", RecipeSource.EDA_RU,
                "https://eda.rambler.ru/recepty/sendvichi/mini-burgery-s-semgoy-58404", AppLocale.RU);
        burger.applyContent(new RecipeContent("Мини-бургеры с семгой", null, 2, 20, Difficulty.EASY, Cuisine.OTHER,
                MealCategory.SNACK, null, bd(300), null, List.of(), List.of(), Set.of()));
        var portion = facts(300, 10, 15, 25);
        var fish = new RecipeIngredient(UUID.randomUUID(), "СЁМГА", bd(200), MeasureUnit.G, bd(100), false, "СЁМГА, 200 г");
        var optional = new RecipeIngredient(UUID.randomUUID(), "Оливковое масло", null, null, BigDecimal.ZERO,
                true, "Оливковое масло, по вкусу");
        burger.replaceIngredients(List.of(fish, optional));
        assertThat(rules.status(burger, true, portion)).isEqualTo(RecipeStatus.NEEDS_REVIEW);
        assertThat(rules.status(burger, false, portion)).isEqualTo(RecipeStatus.IMPORTED);
        var other = recipe(MealCategory.SNACK, 20, bd(300), null);
        other.replaceIngredients(List.of(fish, optional));
        assertThat(rules.status(other, true, portion)).isEqualTo(RecipeStatus.ACTIVE);
        var oil = new RecipeIngredient(UUID.randomUUID(), "Оливковое масло", bd(10), MeasureUnit.G,
                bd(5), false, "Оливковое масло, 10 г");
        burger.replaceIngredients(List.of(oil));
        assertThat(rules.status(burger, true, portion)).isEqualTo(RecipeStatus.NEEDS_REVIEW);
        burger.replaceIngredients(List.of(fish, oil));
        assertThat(rules.status(burger, true, portion)).isEqualTo(RecipeStatus.ACTIVE);
    }

    @Test
    void missingShrimpPreventsDietClaimsEvenWhenEveryListedIngredientMatches() {
        var pasta = Recipe.imported("shrimp", RecipeSource.EDA_RU,
                "https://eda.rambler.ru/recepty/pasta-picca/pasta-v-slivochno-chesnochnom-souse-s-krevetkami-i-sladkim-percem-57972",
                AppLocale.RU);
        pasta.applyContent(new RecipeContent("Паста с креветками", null, 2, 20, Difficulty.EASY, Cuisine.OTHER,
                MealCategory.MAIN, null, bd(300), null, List.of(line(tomato, "100")), List.of(), Set.of()));
        var portion = facts(300, 10, 15, 25);
        assertThat(rules.status(pasta, true, portion)).isEqualTo(RecipeStatus.NEEDS_REVIEW);
        assertThat(rules.tags(pasta, List.of(tomato), true, portion))
                .doesNotContain(Tag.VEGAN, Tag.VEGETARIAN, Tag.GLUTEN_FREE);
    }

    @Test
    void deepFryingOilNeedsReviewEvenWhenTheAmountIsToTaste() {
        Recipe recipe = recipe(MealCategory.MAIN, 30, null, null);
        RecipeIngredient oil = new RecipeIngredient(UUID.randomUUID(), "Масло для фритюра", null, null,
                BigDecimal.ZERO, true, "Масло для фритюра, по вкусу");
        recipe.replaceIngredients(List.of(line(egg, "100"), oil));

        assertThat(rules.status(recipe, true, facts(143, 12.6, 9.5, 0.7))).isEqualTo(RecipeStatus.NEEDS_REVIEW);
        assertThat(rules.status(recipe, true, null)).isEqualTo(RecipeStatus.IMPORTED);
        recipe.replaceIngredients(List.of(line(egg, "100"), toTaste(salt)));
        assertThat(rules.status(recipe, true, facts(143, 12.6, 9.5, 0.7))).isEqualTo(RecipeStatus.ACTIVE);
    }

    @ParameterizedTest
    @CsvSource(textBlock = """
            KG,       800, 200000, NEEDS_REVIEW
            L,         10,   2000, NEEDS_REVIEW
            PIECE,    300,   1275, NEEDS_REVIEW
            TBSP,     100,   1000, NEEDS_REVIEW
            CAN,       30,   1000, NEEDS_REVIEW
            PIECE,    300,    170, ACTIVE
            KG,        10,   1999, ACTIVE
            GLASS,     29,   1100, ACTIVE
            G,       1000,   1000, ACTIVE
            """)
    void checksBothBatchQuantityAndPortionWeightEvenWhenKcalAgree(
            MeasureUnit unit, int quantity, int grams, RecipeStatus expected) {
        Recipe recipe = recipe(MealCategory.MAIN, 30, bd(450), null);
        recipe.replaceIngredients(List.of(new RecipeIngredient(tomato.getId(), "Помидоры", bd(quantity), unit,
                bd(grams), false, "Помидоры, " + quantity + " " + unit)));
        assertThat(rules.status(recipe, true, facts(450, 15, 20, 45))).isEqualTo(expected);
    }

    @Test
    void hiddenRecipeKeepsItsStatus() {
        Recipe recipe = recipe(MealCategory.MAIN, 30, null, null);
        recipe.setStatus(RecipeStatus.HIDDEN);

        recipe.applyCalculation(null, false, Set.of(), Set.of(), RecipeStatus.ACTIVE);

        assertThat(recipe.getStatus()).isEqualTo(RecipeStatus.HIDDEN);
    }

    private static Recipe recipe(MealCategory category, Integer cookTime, BigDecimal sourceKcal, String keywords) {
        Recipe recipe = Recipe.imported("code_" + UUID.randomUUID(), RecipeSource.EDA_RU, "https://x/" + UUID.randomUUID(), AppLocale.RU);
        recipe.applyContent(new RecipeContent("Title", null, 1, cookTime, Difficulty.EASY, Cuisine.OTHER, category,
                null, sourceKcal, keywords, List.of(), List.of(), Set.of()));
        return recipe;
    }

    private static Ingredient ingredient(String code, Diet diet, Set<Allergen> allergens, NutritionFacts per100) {
        return new Ingredient(code, IngredientCategory.OTHER, BaseUnit.G)
                .withFlags(false, diet)
                .withAllergens(allergens)
                .withManualNutrients(per100);
    }

    private static RecipeIngredient line(Ingredient ingredient, String gramsPerPortion) {
        return new RecipeIngredient(ingredient.getId(), ingredient.getCode(), new BigDecimal(gramsPerPortion),
                MeasureUnit.G, new BigDecimal(gramsPerPortion), false, gramsPerPortion + " g " + ingredient.getCode());
    }

    private static RecipeIngredient toTaste(Ingredient ingredient) {
        return new RecipeIngredient(ingredient.getId(), ingredient.getCode(), null, null, BigDecimal.ZERO, true,
                ingredient.getCode() + " to taste");
    }

    private static Map<UUID, Ingredient> byId(Ingredient... ingredients) {
        Map<UUID, Ingredient> map = new java.util.HashMap<>();
        for (Ingredient i : ingredients) {
            map.put(i.getId(), i);
        }
        return map;
    }

    private static NutritionFacts facts(double kcal, double protein, double fat, double carbs) {
        return new NutritionFacts(bd(kcal), bd(protein), bd(fat), bd(carbs), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
    }

    private static BigDecimal bd(double value) {
        return BigDecimal.valueOf(value);
    }
}
