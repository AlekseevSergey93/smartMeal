package org.smart.meal.pricing.cost;

import org.junit.jupiter.api.Test;
import org.smart.meal.catalog.PortionIngredientLine;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class RecipeCostCalculatorTest {

    private static final UUID CHEESE = UUID.randomUUID();
    private static final UUID MILK = UUID.randomUUID();
    private static final UUID SALT = UUID.randomUUID();
    private static final UUID PEPPER = UUID.randomUUID();
    private static final UUID SAFFRON = UUID.randomUUID();
    private static final Map<UUID, BigDecimal> PRICES = Map.of(
            CHEESE, new BigDecimal("0.009"),
            MILK, new BigDecimal("0.001"));

    @Test
    void sumsGramsTimesPricePerGram() {
        UUID recipe = UUID.randomUUID();

        Map<UUID, BigDecimal> costs = RecipeCostCalculator.portionCosts(List.of(
                line(recipe, CHEESE, "100", false, false),
                line(recipe, MILK, "200", false, false)), PRICES);

        assertThat(costs.get(recipe)).isEqualByComparingTo("1.10");
    }

    @Test
    void staplesAndToTasteLinesCostNothing() {
        UUID recipe = UUID.randomUUID();

        Map<UUID, BigDecimal> costs = RecipeCostCalculator.portionCosts(List.of(
                line(recipe, CHEESE, "50", false, false),
                line(recipe, SALT, "2", false, true),          // staple without a price
                line(recipe, PEPPER, null, true, false)), PRICES); // "to taste", no weight, no price

        assertThat(costs.get(recipe)).isEqualByComparingTo("0.45");
    }

    @Test
    void costIsUnknownWhenALineCannotBePriced() {
        UUID unmatched = UUID.randomUUID();
        UUID noWeight = UUID.randomUUID();
        UUID noPrice = UUID.randomUUID();
        UUID priced = UUID.randomUUID();

        Map<UUID, BigDecimal> costs = RecipeCostCalculator.portionCosts(List.of(
                line(unmatched, CHEESE, "100", false, false),
                line(unmatched, null, "50", false, false),
                line(noWeight, CHEESE, null, false, false),
                line(noPrice, CHEESE, "100", false, false),
                line(noPrice, SAFFRON, "1", false, false),
                line(priced, MILK, "100", false, false)), PRICES);

        assertThat(costs).containsOnlyKeys(priced);
    }

    @Test
    void roundsToCentsHalfUp() {
        UUID recipe = UUID.randomUUID();

        Map<UUID, BigDecimal> costs = RecipeCostCalculator.portionCosts(List.of(
                line(recipe, MILK, "125", false, false),
                line(recipe, MILK, "0.5", false, false)), PRICES); // 0.1255

        assertThat(costs.get(recipe)).isEqualByComparingTo("0.13").hasScaleOf(2);
    }

    @Test
    void recipeOfStaplesOnlyCostsNothing() {
        UUID recipe = UUID.randomUUID();

        assertThat(RecipeCostCalculator.portionCosts(List.of(line(recipe, SALT, "5", false, true)), PRICES))
                .containsEntry(recipe, new BigDecimal("0.00"));
    }

    private static PortionIngredientLine line(UUID recipe, UUID ingredient, String grams, boolean toTaste,
                                              boolean staple) {
        return new PortionIngredientLine(recipe, ingredient, "line", grams == null ? null : new BigDecimal(grams),
                toTaste, staple);
    }
}
