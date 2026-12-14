package org.smart.meal.planning;

import java.util.UUID;

/** The plan (or its day, variant, meal) does not exist, or the plan belongs to another user. */
public class MealPlanNotFoundException extends RuntimeException {

    public MealPlanNotFoundException(UUID id) {
        super("Meal plan not found: " + id);
    }

    public MealPlanNotFoundException(String message) {
        super(message);
    }
}
