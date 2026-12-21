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
import org.smart.meal.nutrition.NutritionFacts;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class RecipeRulesTest {

    private final RecipeRules rules = new RecipeRules(
            new CatalogRulesProperties(new BigDecimal("0.25"), BigDecimal.TEN, new BigDecimal("0.25"), new BigDecimal("0.20"), 30));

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

        recipe.applyCalculation(null, Set.of(), Set.of(), RecipeStatus.ACTIVE);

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
