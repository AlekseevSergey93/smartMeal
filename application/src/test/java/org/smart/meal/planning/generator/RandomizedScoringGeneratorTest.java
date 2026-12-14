package org.smart.meal.planning.generator;

import org.junit.jupiter.api.Test;
import org.smart.meal.catalog.MealCategory;
import org.smart.meal.planning.MealPlanGenerationException;
import org.smart.meal.planning.MealSlot;
import org.smart.meal.planning.infrastructure.PlanningProperties;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.UUID;
import java.util.function.IntFunction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.smart.meal.planning.generator.TestPlanning.TARGET;

class RandomizedScoringGeneratorTest {

    private static final LocalDate START = LocalDate.of(2026, 12, 14);

    private final PlanningProperties properties = TestPlanning.properties();
    private final RandomizedScoringGenerator generator = new RandomizedScoringGenerator(properties);

    @Test
    void bestVariantOfEveryDayIsWithinTolerances() {
        List<PlannerRecipe> catalog = TestPlanning.catalog(60, 1);
        List<GeneratedDay> days = generate(catalog, 7, 3, Map.of(), 42);

        assertThat(days).hasSize(7);
        for (GeneratedDay day : days) {
            assertThat(day.variants()).hasSize(3);
            GeneratedVariant best = day.variants().getFirst();
            assertThat(best.withinTolerance()).as("day %d", day.dayNo()).isTrue();
            assertThat(Math.abs(best.totals().kcal() - TARGET.kcal()) / TARGET.kcal()).isLessThanOrEqualTo(0.10);
            assertThat(Math.abs(best.totals().protein() - TARGET.protein()) / TARGET.protein())
                    .isLessThanOrEqualTo(0.15);
            // variants are ordered by score
            assertThat(day.variants()).extracting(GeneratedVariant::score).isSorted();
        }
    }

    @Test
    void totalsMatchRecipesAndMultipliers() {
        List<PlannerRecipe> catalog = TestPlanning.catalog(40, 2);
        Map<UUID, PlannerRecipe> byId = TestPlanning.byId(catalog);

        for (GeneratedDay day : generate(catalog, 3, 4, Map.of(), 7)) {
            for (GeneratedVariant variant : day.variants()) {
                Macros expected = Macros.ZERO;
                for (MealChoice meal : variant.meals()) {
                    expected = expected.plus(byId.get(meal.recipeId()).portion()
                            .scale(meal.portionMultiplier().doubleValue()));
                }
                assertThat(variant.totals().kcal()).isCloseTo(expected.kcal(), org.assertj.core.data.Offset.offset(1e-6));
                assertThat(variant.cost()).as("prices unknown").isNull();
            }
        }
    }

    @Test
    void mealsFitSlotCategoriesAndPortionRules() {
        List<PlannerRecipe> catalog = TestPlanning.catalog(40, 3);
        Map<UUID, PlannerRecipe> byId = TestPlanning.byId(catalog);
        List<MealSpec> specs = TestPlanning.meals(properties, 4);

        for (GeneratedDay day : generate(catalog, 3, 4, Map.of(), 11)) {
            for (GeneratedVariant variant : day.variants()) {
                assertThat(variant.meals()).extracting(MealChoice::slot)
                        .containsExactly(MealSlot.BREAKFAST, MealSlot.SNACK, MealSlot.LUNCH, MealSlot.DINNER);
                for (MealChoice meal : variant.meals()) {
                    MealSpec spec = specs.get(meal.mealNo() - 1);
                    PlannerRecipe recipe = byId.get(meal.recipeId());
                    assertThat(spec.categories()).contains(recipe.category());

                    BigDecimal multiplier = meal.portionMultiplier();
                    assertThat(multiplier).isBetween(new BigDecimal("0.75"), new BigDecimal("1.50"));
                    assertThat(multiplier.remainder(new BigDecimal("0.25")).signum()).isZero();

                    double slotKcal = TARGET.kcal() * spec.kcalShare();
                    double kcal = recipe.portion().kcal() * multiplier.doubleValue();
                    assertThat(Math.abs(kcal - slotKcal) / slotKcal).isLessThanOrEqualTo(0.25 + 1e-9);
                }
            }
        }
    }

    @Test
    void noRepeatsWithinDayAndRepeatInterval() {
        List<GeneratedDay> days = generate(TestPlanning.catalog(60, 4), 7, 3, Map.of(), 5);

        Map<UUID, List<Integer>> usedOnDays = new HashMap<>();
        for (GeneratedDay day : days) {
            for (GeneratedVariant variant : day.variants()) {
                Set<UUID> ids = new HashSet<>();
                variant.meals().forEach(m -> assertThat(ids.add(m.recipeId())).as("repeat within a day").isTrue());
            }
            day.variants().stream().flatMap(v -> v.meals().stream()).map(MealChoice::recipeId).distinct()
                    .forEach(id -> usedOnDays.computeIfAbsent(id, k -> new ArrayList<>()).add(day.dayNo()));
        }
        usedOnDays.forEach((id, dayNos) -> {
            for (int i = 1; i < dayNos.size(); i++) {
                assertThat(dayNos.get(i) - dayNos.get(i - 1)).as("recipe %s on days %s", id, dayNos)
                        .isGreaterThanOrEqualTo(3);
            }
        });
    }

    @Test
    void variantsOfDayShareAtMostOneRecipe() {
        for (GeneratedDay day : generate(TestPlanning.catalog(60, 5), 7, 4, Map.of(), 9)) {
            List<GeneratedVariant> variants = day.variants();
            for (int i = 0; i < variants.size(); i++) {
                for (int j = i + 1; j < variants.size(); j++) {
                    Set<UUID> a = ids(variants.get(i));
                    a.retainAll(ids(variants.get(j)));
                    assertThat(a).as("day %d, variants %d and %d", day.dayNo(), i + 1, j + 1).hasSizeLessThanOrEqualTo(1);
                }
            }
        }
    }

    @Test
    void recipesOfPreviousPlansAreNotRepeatedWithinInterval() {
        List<PlannerRecipe> catalog = TestPlanning.catalog(30, 6);
        // every breakfast recipe but one was eaten yesterday
        List<PlannerRecipe> breakfasts = catalog.stream().filter(r -> r.category() == MealCategory.BREAKFAST).toList();
        Map<UUID, Set<LocalDate>> previous = new HashMap<>();
        breakfasts.subList(1, breakfasts.size()).forEach(r -> previous.put(r.id(), Set.of(START.minusDays(1))));
        PlannerRecipe fresh = breakfasts.getFirst();

        // make the fresh breakfast fit the slot (600 kcal for 3 meals × 30%)
        List<PlannerRecipe> adjusted = new ArrayList<>(catalog);
        adjusted.remove(fresh);
        PlannerRecipe fitting = new PlannerRecipe(fresh.id(), MealCategory.BREAKFAST, new Macros(600, 36, 20, 69), null);
        adjusted.add(fitting);

        GeneratedDay day1 = generate(adjusted, 1, 3, previous, 3).getFirst();
        assertThat(day1.variants()).allSatisfy(v ->
                assertThat(v.meals().getFirst().recipeId()).isEqualTo(fresh.id()));
    }

    @Test
    void smallPoolFallsBackToPenalizedRepeats() {
        List<PlannerRecipe> catalog = new ArrayList<>(TestPlanning.catalog(30, 7));
        catalog.removeIf(r -> r.category() == MealCategory.BREAKFAST);
        PlannerRecipe onlyBreakfast = TestPlanning.recipe(MealCategory.BREAKFAST, 600, 0.24, 0.30, null);
        catalog.add(onlyBreakfast);

        List<GeneratedDay> days = generate(catalog, 3, 3, Map.of(), 1);

        assertThat(days).hasSize(3);
        assertThat(days.get(1).variants().getFirst().meals().getFirst().recipeId()).isEqualTo(onlyBreakfast.id());
        // the repeat on day 2 is penalized: same menu quality would score lower on day 1
        assertThat(days.get(1).variants().getFirst().score()).isGreaterThanOrEqualTo(properties.weights().repeat());
    }

    @Test
    void noSuitableRecipeForSlotFails() {
        List<PlannerRecipe> catalog = new ArrayList<>(TestPlanning.catalog(10, 8));
        catalog.removeIf(r -> r.category() == MealCategory.BREAKFAST);

        assertThatThrownBy(() -> generate(catalog, 1, 3, Map.of(), 1))
                .isInstanceOf(MealPlanGenerationException.class)
                .hasMessageContaining("BREAKFAST");
    }

    @Test
    void budgetOverrunIsPenalized() {
        DayEvaluator evaluator = new DayEvaluator(properties.weights(), properties.tolerance());
        double withinBudget = evaluator.score(TARGET, TARGET, priced(10.0, TARGET.kcal()), 12.0, 0);
        double overBudget = evaluator.score(TARGET, TARGET, priced(15.0, TARGET.kcal()), 12.0, 0);
        double noPrices = evaluator.score(TARGET, TARGET, DayCost.EMPTY.plus(null, TARGET.kcal(), 1), 12.0, 0);
        double noBudget = evaluator.score(TARGET, TARGET, priced(15.0, TARGET.kcal()), null, 0);

        assertThat(withinBudget).isZero();
        assertThat(noPrices).isZero();
        assertThat(noBudget).isZero();
        assertThat(overBudget).isEqualTo(3 * 3.0 / 12.0);
    }

    /** A meal without a price does not switch the budget off: priced meals get their kcal share of the budget. */
    @Test
    void budgetAppliesToPricedMealsWhenSomePricesAreUnknown() {
        DayEvaluator evaluator = new DayEvaluator(properties.weights(), properties.tolerance());
        // priced meals: half of the day kcal → half of the 12 € budget
        DayCost withinShare = priced(5.0, 1000).plus(null, 1000, 1);
        DayCost overShare = priced(9.0, 1000).plus(null, 1000, 1);

        assertThat(withinShare.total()).as("the day cost is unknown").isNull();
        assertThat(evaluator.score(TARGET, TARGET, withinShare, 12.0, 0)).isZero();
        assertThat(evaluator.score(TARGET, TARGET, overShare, 12.0, 0)).isCloseTo(3 * 3.0 / 6.0,
                org.assertj.core.data.Offset.offset(1e-9));
    }

    @Test
    void costOfVariantIsSumOfPricedPortions() {
        List<PlannerRecipe> catalog = withCosts(TestPlanning.catalog(40, 12), i -> 1.0 + i % 5);
        Map<UUID, PlannerRecipe> byId = TestPlanning.byId(catalog);

        for (GeneratedDay day : generate(catalog, 2, 3, Map.of(), 5)) {
            for (GeneratedVariant variant : day.variants()) {
                double expected = 0;
                for (MealChoice meal : variant.meals()) {
                    expected += byId.get(meal.recipeId()).portionCost() * meal.portionMultiplier().doubleValue();
                }
                assertThat(variant.cost()).isCloseTo(expected, org.assertj.core.data.Offset.offset(1e-6));
            }
        }
    }

    /**
     * A third of the recipes has no price, a third is cheap, a third is far too expensive for the budget. Days
     * mixing an unpriced recipe with expensive ones must not escape the budget: the best days avoid expensive ones.
     */
    @Test
    void tightBudgetAvoidsExpensiveRecipesEvenNextToUnpricedOnes() {
        List<PlannerRecipe> catalog = withCosts(TestPlanning.catalog(60, 13),
                i -> switch (i % 3) {
                    case 0 -> null;
                    case 1 -> 1.0;
                    default -> 10.0;
                });
        Map<UUID, PlannerRecipe> byId = TestPlanning.byId(catalog);

        List<GeneratedDay> days = generator.generate(new GenerationInput(START, 3, TestPlanning.meals(properties, 3),
                TARGET, 6.0, catalog, Map.of(), new SplittableRandom(21)));

        for (GeneratedDay day : days) {
            GeneratedVariant best = day.variants().getFirst();
            assertThat(best.meals()).as("day %d", day.dayNo())
                    .noneMatch(meal -> Double.valueOf(10.0).equals(byId.get(meal.recipeId()).portionCost()));
            assertThat(best.withinTolerance()).isTrue();
        }
    }

    @Test
    void sameSeedGivesSameMenu() {
        List<PlannerRecipe> catalog = TestPlanning.catalog(40, 9);
        assertThat(generate(catalog, 3, 3, Map.of(), 77)).isEqualTo(generate(catalog, 3, 3, Map.of(), 77));
    }

    /** NFR-06: a 7-day menu in ≤ 2 s; a large catalog and 6 meals per day. */
    @Test
    void sevenDaysWithLargeCatalogTakesLessThanTwoSeconds() {
        List<PlannerRecipe> catalog = TestPlanning.catalog(1000, 10);
        generate(catalog, 7, 6, Map.of(), 1); // JIT warm-up

        long started = System.nanoTime();
        List<GeneratedDay> days = generate(catalog, 7, 6, Map.of(), 2);
        Duration elapsed = Duration.ofNanos(System.nanoTime() - started);

        assertThat(days).hasSize(7);
        assertThat(elapsed).isLessThan(Duration.ofSeconds(2));
    }

    private List<GeneratedDay> generate(List<PlannerRecipe> catalog, int days, int mealsPerDay,
                                        Map<UUID, Set<LocalDate>> previous, long seed) {
        return generator.generate(new GenerationInput(START, days, TestPlanning.meals(properties, mealsPerDay), TARGET,
                null, catalog, previous, new SplittableRandom(seed)));
    }

    private static DayCost priced(double cost, double kcal) {
        return DayCost.EMPTY.plus(cost, kcal, 1);
    }

    /** The catalog with portion costs by recipe index; {@code null} = no price. */
    private static List<PlannerRecipe> withCosts(List<PlannerRecipe> catalog, IntFunction<Double> cost) {
        List<PlannerRecipe> priced = new ArrayList<>(catalog.size());
        for (int i = 0; i < catalog.size(); i++) {
            PlannerRecipe r = catalog.get(i);
            priced.add(new PlannerRecipe(r.id(), r.category(), r.portion(), cost.apply(i)));
        }
        return priced;
    }

    private static Set<UUID> ids(GeneratedVariant variant) {
        Set<UUID> ids = new HashSet<>();
        variant.meals().forEach(m -> ids.add(m.recipeId()));
        return ids;
    }
}
