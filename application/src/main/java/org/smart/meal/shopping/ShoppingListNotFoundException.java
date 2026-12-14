package org.smart.meal.shopping;

/**
 * The list (or its position) does not exist or belongs to another user. Right after a plan is confirmed
 * the list may not be built yet: it is built asynchronously from the event.
 */
public class ShoppingListNotFoundException extends RuntimeException {

    public ShoppingListNotFoundException(String message) {
        super(message);
    }
}
