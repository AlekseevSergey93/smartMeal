package org.smart.meal.shopping.domain;

import org.junit.jupiter.api.Test;
import org.smart.meal.catalog.PortionIngredientLine;
import org.smart.meal.shopping.domain.ShoppingListAggregator.AggregatedItem;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ShoppingListAggregatorTest {

    private static final UUID OMELET = UUID.randomUUID();
    private static final UUID STEW = UUID.randomUUID();
    private static final UUID CHICKEN = UUID.randomUUID();
    private static final UUID EGG = UUID.randomUUID();
    private static final UUID SALT = UUID.randomUUID();

    @Test
    void sumsGramsPerPortionTimesPortionsOfAllMealsByIngredient() {
        // stew is planned twice (×1.5 and ×1) = 2.5 portions, omelet once ×0.75
        Map<UUID, BigDecimal> portions = portions(OMELET, "0.75", STEW, "2.5");
        List<PortionIngredientLine> lines = List.of(
                line(STEW, CHICKEN, "chicken", "200", false),
                line(OMELET, EGG, "eggs", "100", false),
                line(OMELET, CHICKEN, "chicken fillet", "40", false),
                line(STEW, SALT, "salt", "2", true));

        List<AggregatedItem> items = ShoppingListAggregator.aggregate(portions, lines);

        // menu order: omelet lines first, then the new lines of the stew
        assertThat(items).extracting(AggregatedItem::ingredientId).containsExactly(EGG, CHICKEN, SALT);
        assertThat(items.get(0).totalGrams()).isEqualByComparingTo("75");
        assertThat(items.get(1).totalGrams()).isEqualByComparingTo("530"); // 40 × 0.75 + 200 × 2.5
        assertThat(items.get(1).name()).isEqualTo("chicken fillet");
        assertThat(items.get(2).staple()).isTrue();
        assertThat(items).noneMatch(AggregatedItem::amountIncomplete);
    }

    @Test
    void keepsUnmatchedLinesMergedByNormalizedName() {
        Map<UUID, BigDecimal> portions = portions(OMELET, "1", STEW, "2");
        List<PortionIngredientLine> lines = List.of(
                line(OMELET, null, " Соус  Табаско", "5", false),
                line(STEW, null, "соус табаско", "10", false),
                line(STEW, null, "кинза", "15", false));

        List<AggregatedItem> items = ShoppingListAggregator.aggregate(portions, lines);

        assertThat(items).hasSize(2);
        assertThat(items.get(0).ingredientId()).isNull();
        assertThat(items.get(0).name()).isEqualTo("Соус  Табаско");
        assertThat(items.get(0).totalGrams()).isEqualByComparingTo("25");
        assertThat(items.get(0).staple()).isFalse();
        assertThat(items.get(1).name()).isEqualTo("кинза");
    }

    @Test
    void marksAmountIncompleteWhenSomeLinesHaveNoWeight() {
        Map<UUID, BigDecimal> portions = portions(OMELET, "1", STEW, "1");
        List<PortionIngredientLine> lines = List.of(
                line(OMELET, CHICKEN, "chicken", "100", false),
                line(STEW, CHICKEN, "chicken (1 can)", null, false),
                line(STEW, SALT, "salt to taste", null, true));

        List<AggregatedItem> items = ShoppingListAggregator.aggregate(portions, lines);

        assertThat(items.get(0).totalGrams()).isEqualByComparingTo("100");
        assertThat(items.get(0).amountIncomplete()).isTrue();
        assertThat(items.get(1).totalGrams()).as("no line has a weight").isNull();
        assertThat(items.get(1).amountIncomplete()).isTrue();
    }

    @Test
    void ignoresLinesOfRecipesNotInThePlan() {
        List<AggregatedItem> items = ShoppingListAggregator.aggregate(portions(OMELET, "1"),
                List.of(line(STEW, CHICKEN, "chicken", "100", false)));

        assertThat(items).isEmpty();
    }

    private static Map<UUID, BigDecimal> portions(Object... recipeAndPortions) {
        Map<UUID, BigDecimal> portions = new LinkedHashMap<>();
        for (int i = 0; i < recipeAndPortions.length; i += 2) {
            portions.put((UUID) recipeAndPortions[i], new BigDecimal((String) recipeAndPortions[i + 1]));
        }
        return portions;
    }

    private static PortionIngredientLine line(UUID recipe, UUID ingredient, String name, String grams, boolean staple) {
        return new PortionIngredientLine(recipe, ingredient, name, grams == null ? null : new BigDecimal(grams),
                grams == null, staple);
    }
}
