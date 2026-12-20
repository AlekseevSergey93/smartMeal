package org.smart.meal.planning.generator;

import org.junit.jupiter.api.Test;
import org.smart.meal.catalog.MealCategory;
import org.smart.meal.planning.MealSlot;
import org.smart.meal.planning.infrastructure.PlanningProperties;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PlanningPropertiesTest {

    @Test
    void defaultsCoverOneToSixMealsWithSharesAddingUpToOne() {
        PlanningProperties properties = TestPlanning.properties();
        for (int meals = 1; meals <= PlanningProperties.MAX_MEALS_PER_DAY; meals++) {
            List<PlanningProperties.SlotShare> shares = properties.slotsFor(meals);
            assertThat(shares).hasSize(meals);
            assertThat(shares.stream().map(PlanningProperties.SlotShare::share).reduce(BigDecimal.ZERO, BigDecimal::add))
                    .isEqualByComparingTo("1");
        }
        assertThat(properties.slotCategories()).containsOnlyKeys(MealSlot.values());
    }

    @Test
    void sixthMealIsASnackAndCannotBeConfiguredAsASauce() {
        PlanningProperties defaults = TestPlanning.properties();
        var last = defaults.slotsFor(6).getLast();
        assertThat(last.slot()).isEqualTo(MealSlot.SNACK);
        assertThat(last.share().multiply(BigDecimal.valueOf(1500))).isEqualByComparingTo("150");
        assertThat(defaults.slotCategories().get(last.slot()))
                .containsExactlyInAnyOrder(MealCategory.SNACK, MealCategory.SALAD, MealCategory.DESSERT);
        assertThatThrownBy(() -> new PlanningProperties(null, Map.of(MealSlot.SNACK, Set.of(MealCategory.SAUCE)),
                defaults.tolerance(), defaults.portion(), defaults.weights(), 10, 3, 1, 3, BigDecimal.ONE, 10))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void singleDistributionCanBeOverridden() {
        PlanningProperties properties = new PlanningProperties(
                Map.of(2, List.of(new PlanningProperties.SlotShare(MealSlot.LUNCH, new BigDecimal("0.5")),
                        new PlanningProperties.SlotShare(MealSlot.DINNER, new BigDecimal("0.5")))),
                null, TestPlanning.properties().tolerance(), TestPlanning.properties().portion(),
                TestPlanning.properties().weights(), 10, 3, 1, 3, BigDecimal.ONE, 10);

        assertThat(properties.slotsFor(2)).extracting(PlanningProperties.SlotShare::slot)
                .containsExactly(MealSlot.LUNCH, MealSlot.DINNER);
        assertThat(properties.slotsFor(3)).hasSize(3);
    }

    @Test
    void sharesNotAddingUpToOneAreRejected() {
        PlanningProperties defaults = TestPlanning.properties();
        assertThatThrownBy(() -> new PlanningProperties(
                Map.of(1, List.of(new PlanningProperties.SlotShare(MealSlot.LUNCH, new BigDecimal("0.9")))),
                null, defaults.tolerance(), defaults.portion(), defaults.weights(), 10, 3, 1, 3, BigDecimal.ONE, 10))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("slots[1]");
    }

    @Test
    void portionFitterPicksNearestStepWithinBounds() {
        PortionFitter fitter = new PortionFitter(TestPlanning.properties().portion());

        assertThat(fitter.fit(400, 600)).isEqualTo(1.5);
        assertThat(fitter.fit(400, 500)).isEqualTo(1.25);
        assertThat(fitter.fit(400, 2000)).isEqualTo(1.5);
        assertThat(fitter.fit(800, 300)).isEqualTo(0.75);
        assertThat(fitter.next(1.5, 1)).isEqualTo(1.5);
        assertThat(fitter.next(1.0, -1)).isEqualTo(0.75);
    }
}
