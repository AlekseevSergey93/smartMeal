package org.smart.meal.planning.generator;

import org.smart.meal.catalog.MealCategory;
import org.smart.meal.planning.infrastructure.PlanningProperties;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.UUID;

/** Defaults of {@link PlanningProperties} and a synthetic catalog for generator tests. */
final class TestPlanning {

    static final Macros TARGET = new Macros(2000, 120, 67, 230);

    private TestPlanning() {
    }

    static PlanningProperties properties() {
        return properties(3);
    }

    static PlanningProperties properties(int repeatIntervalDays) {
        return new PlanningProperties(null, null,
                new PlanningProperties.Tolerance(0.10, 0.15, 0.25),
                new PlanningProperties.Portion(new BigDecimal("0.75"), new BigDecimal("1.5"), new BigDecimal("0.25")),
                new PlanningProperties.Weights(4, 2, 1, 1, 3, 2),
                200, 3, 1, repeatIntervalDays, new BigDecimal("0.8"), 10);
    }

    static List<MealSpec> meals(PlanningProperties properties, int mealsPerDay) {
        List<PlanningProperties.SlotShare> shares = properties.slotsFor(mealsPerDay);
        List<MealSpec> meals = new ArrayList<>();
        for (int i = 0; i < shares.size(); i++) {
            meals.add(new MealSpec(i + 1, shares.get(i).slot(), shares.get(i).share().doubleValue(),
                    properties.slotCategories().get(shares.get(i).slot())));
        }
        return meals;
    }

    /**
     * {@code perCategory} recipes of every category: 200–750 kcal per portion, macro shares around a
     * balanced diet (protein 15–35%, fat 20–40% of kcal).
     */
    static List<PlannerRecipe> catalog(int perCategory, long seed) {
        SplittableRandom random = new SplittableRandom(seed);
        List<PlannerRecipe> recipes = new ArrayList<>();
        for (MealCategory category : MealCategory.values()) {
            for (int i = 0; i < perCategory; i++) {
                recipes.add(recipe(category, 200 + random.nextDouble() * 550, 0.15 + random.nextDouble() * 0.20,
                        0.20 + random.nextDouble() * 0.20, null));
            }
        }
        return recipes;
    }

    static PlannerRecipe recipe(MealCategory category, double kcal, double proteinShare, double fatShare, Double cost) {
        double carbsShare = 1 - proteinShare - fatShare;
        return new PlannerRecipe(UUID.randomUUID(), category,
                new Macros(kcal, kcal * proteinShare / 4, kcal * fatShare / 9, kcal * carbsShare / 4), cost);
    }

    static Set<MealCategory> categoriesOf(PlanningProperties properties, MealSpec meal) {
        return properties.slotCategories().get(meal.slot());
    }

    static Map<UUID, PlannerRecipe> byId(List<PlannerRecipe> recipes) {
        Map<UUID, PlannerRecipe> map = new java.util.HashMap<>();
        recipes.forEach(r -> map.put(r.id(), r));
        return map;
    }
}
