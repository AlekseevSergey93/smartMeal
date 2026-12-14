package org.smart.meal.nutrition;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Energy (kcal) and nutrients (grams) of an amount of food. Values are never null.
 */
public record NutritionFacts(
        BigDecimal kcal,
        BigDecimal protein,
        BigDecimal fat,
        BigDecimal carbs,
        BigDecimal fiber,
        BigDecimal sugar,
        BigDecimal salt
) {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    public static final NutritionFacts ZERO = new NutritionFacts(
            BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
            BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);

    public NutritionFacts {
        Objects.requireNonNull(kcal, "kcal");
        Objects.requireNonNull(protein, "protein");
        Objects.requireNonNull(fat, "fat");
        Objects.requireNonNull(carbs, "carbs");
        Objects.requireNonNull(fiber, "fiber");
        Objects.requireNonNull(sugar, "sugar");
        Objects.requireNonNull(salt, "salt");
    }

    /** Nutrients of {@code grams} of a food given its nutrients per 100 g. */
    public static NutritionFacts ofGrams(NutritionFacts per100g, BigDecimal grams) {
        return per100g.scale(grams.divide(HUNDRED, 6, RoundingMode.HALF_UP));
    }

    public NutritionFacts plus(NutritionFacts other) {
        return new NutritionFacts(
                kcal.add(other.kcal), protein.add(other.protein), fat.add(other.fat), carbs.add(other.carbs),
                fiber.add(other.fiber), sugar.add(other.sugar), salt.add(other.salt));
    }

    public NutritionFacts scale(BigDecimal factor) {
        return new NutritionFacts(
                kcal.multiply(factor), protein.multiply(factor), fat.multiply(factor), carbs.multiply(factor),
                fiber.multiply(factor), sugar.multiply(factor), salt.multiply(factor));
    }

    public NutritionFacts rounded(int scale) {
        return new NutritionFacts(
                round(kcal, scale), round(protein, scale), round(fat, scale), round(carbs, scale),
                round(fiber, scale), round(sugar, scale), round(salt, scale));
    }

    private static BigDecimal round(BigDecimal value, int scale) {
        return value.setScale(scale, RoundingMode.HALF_UP);
    }
}
