package org.smart.meal.catalog.domain;

import org.smart.meal.catalog.Cuisine;
import org.smart.meal.catalog.Difficulty;
import org.smart.meal.catalog.Equipment;
import org.smart.meal.catalog.MealCategory;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

/** Recipe content produced by the import pipeline, in the source language. */
public record RecipeContent(
        String title,
        String description,
        int servings,
        Integer cookTimeMin,
        Difficulty difficulty,
        Cuisine cuisine,
        MealCategory mealCategory,
        String sourceImageUrl,
        BigDecimal sourceKcal,
        String sourceKeywords,
        List<RecipeIngredient> ingredients,
        List<StepContent> steps,
        Set<Equipment> equipment
) {

    public record StepContent(String text, Integer durationMin, String imageUrl) {
    }
}
