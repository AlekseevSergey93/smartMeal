package org.smart.meal.catalog;

import java.util.UUID;

public class RecipeNotFoundException extends RuntimeException {

    public RecipeNotFoundException(UUID id) {
        super("Recipe " + id + " not found");
    }
}
