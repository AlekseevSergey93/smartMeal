package org.smart.meal.planning.generator;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.random.RandomGenerator;

/**
 * @param meals        meal positions of every day
 * @param dailyTarget  target of one day
 * @param dayBudget    budget of one day in EUR, {@code null} = no budget
 * @param recipes      candidates that already satisfy the user's restrictions
 * @param previousUses dates on which recipes were planned before (confirmed plans), for the repeat interval
 * @param random       source of randomness (seeded in tests)
 */
public record GenerationInput(
        LocalDate startDate,
        int days,
        List<MealSpec> meals,
        Macros dailyTarget,
        Double dayBudget,
        List<PlannerRecipe> recipes,
        Map<UUID, Set<LocalDate>> previousUses,
        RandomGenerator random
) {

    public GenerationInput {
        meals = List.copyOf(meals);
        recipes = List.copyOf(recipes);
        previousUses = Map.copyOf(previousUses);
    }
}
