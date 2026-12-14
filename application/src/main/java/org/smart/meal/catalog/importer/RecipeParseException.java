package org.smart.meal.catalog.importer;

/** Raw recipe data cannot be turned into a recipe (missing required fields). */
public class RecipeParseException extends RuntimeException {

    public RecipeParseException(String message) {
        super(message);
    }
}
