package org.smart.meal.planning.generator;

import java.util.List;

/**
 * Strategy of the menu generation (ADR-7): can be replaced (ILP, LLM) without changing the API.
 */
public interface MenuGenerator {

    /**
     * Builds up to {@code variantsPerDay} variants for every day of the plan.
     *
     * @throws org.smart.meal.planning.MealPlanGenerationException if a meal has no suitable recipe
     */
    List<GeneratedDay> generate(GenerationInput input);
}
