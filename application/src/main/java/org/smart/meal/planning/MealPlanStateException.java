package org.smart.meal.planning;

/** The action is not allowed in the current state of the plan, e.g. a confirmed plan is edited (409). */
public class MealPlanStateException extends RuntimeException {

    public MealPlanStateException(String message) {
        super(message);
    }
}
