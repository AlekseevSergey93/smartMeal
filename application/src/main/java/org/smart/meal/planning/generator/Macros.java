package org.smart.meal.planning.generator;

import org.smart.meal.catalog.PortionNutrition;
import org.smart.meal.nutrition.NutritionTarget;

/** kcal and grams of protein, fat, carbs; doubles for fast scoring of many random days. */
public record Macros(double kcal, double protein, double fat, double carbs) {

    public static final Macros ZERO = new Macros(0, 0, 0, 0);

    public static Macros of(PortionNutrition nutrition) {
        return new Macros(nutrition.kcal().doubleValue(), nutrition.protein().doubleValue(),
                nutrition.fat().doubleValue(), nutrition.carbs().doubleValue());
    }

    public static Macros of(NutritionTarget target) {
        return new Macros(target.kcal(), target.protein().doubleValue(), target.fat().doubleValue(),
                target.carbs().doubleValue());
    }

    public Macros plus(Macros other) {
        return new Macros(kcal + other.kcal, protein + other.protein, fat + other.fat, carbs + other.carbs);
    }

    public Macros minus(Macros other) {
        return new Macros(kcal - other.kcal, protein - other.protein, fat - other.fat, carbs - other.carbs);
    }

    public Macros scale(double factor) {
        return new Macros(kcal * factor, protein * factor, fat * factor, carbs * factor);
    }
}
