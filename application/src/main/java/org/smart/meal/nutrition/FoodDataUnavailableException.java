package org.smart.meal.nutrition;

public class FoodDataUnavailableException extends RuntimeException {

    public FoodDataUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
