package org.smart.meal.planning;

/** No menu can be built: e.g. no recipe matches the restrictions for a meal (422). */
public class MealPlanGenerationException extends RuntimeException {

    public MealPlanGenerationException(String message) {
        super(message);
    }
}
