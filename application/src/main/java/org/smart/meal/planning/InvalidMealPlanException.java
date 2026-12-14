package org.smart.meal.planning;

/** Invalid generation parameters or meal change (400). */
public class InvalidMealPlanException extends RuntimeException {

    public InvalidMealPlanException(String message) {
        super(message);
    }
}
