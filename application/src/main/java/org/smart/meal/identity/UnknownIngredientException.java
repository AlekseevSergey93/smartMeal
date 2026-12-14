package org.smart.meal.identity;

import java.util.Collection;

public class UnknownIngredientException extends RuntimeException {

    public UnknownIngredientException(Collection<String> codes) {
        super("Unknown ingredient codes: " + codes);
    }
}
