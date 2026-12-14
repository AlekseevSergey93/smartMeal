package org.smart.meal.planning.generator;

import java.util.List;

/**
 * @param cost {@code null} if the cost of any meal is unknown
 */
public record GeneratedVariant(List<MealChoice> meals, Macros totals, Double cost, double score,
                               boolean withinTolerance) {

    public GeneratedVariant {
        meals = List.copyOf(meals);
    }
}
