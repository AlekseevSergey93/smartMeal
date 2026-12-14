package org.smart.meal.catalog;

/**
 * @param text     step text in the requested locale (falls back like the recipe texts)
 * @param imageUrl local photo URL, {@code null} when there is none or it is not downloaded yet
 */
public record RecipeStepView(int number, String text, Integer durationMin, String imageUrl) {
}
