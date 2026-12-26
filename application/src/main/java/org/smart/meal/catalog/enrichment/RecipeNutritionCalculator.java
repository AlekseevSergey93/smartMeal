package org.smart.meal.catalog.enrichment;

import org.smart.meal.catalog.domain.Ingredient;
import org.smart.meal.catalog.domain.RecipeIngredient;
import org.smart.meal.nutrition.NutritionFacts;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiFunction;

/**
 * nutrients(portion) = Σ nutritionGrams(i) × nutrient_100(i) / 100 (docs/domain/nutrition.md).
 * The result is only produced when every line with a weight is matched and its ingredient has
 * nutrients; a partial sum would silently understate kcal.
 */
public final class RecipeNutritionCalculator {

    private RecipeNutritionCalculator() {
    }

    public static Optional<NutritionFacts> perPortion(List<RecipeIngredient> lines, Map<UUID, Ingredient> ingredients) {
        return sum(lines, ingredients, (ingredient, line) -> line.hasReviewedYield()
                ? UsdaRecipeNutrients.per100g(ingredient, line) : ingredient.nutritionPer100g());
    }

    static Optional<NutritionFacts> usdaPerPortion(List<RecipeIngredient> lines, Map<UUID, Ingredient> ingredients) {
        return sum(lines, ingredients, UsdaRecipeNutrients::per100g);
    }

    private static Optional<NutritionFacts> sum(List<RecipeIngredient> lines, Map<UUID, Ingredient> ingredients,
            BiFunction<Ingredient, RecipeIngredient, Optional<NutritionFacts>> lookup) {
        NutritionFacts total = NutritionFacts.ZERO;
        for (RecipeIngredient line : lines) {
            if (contributesNothing(line)) {
                continue;
            }
            if (line.nutritionGrams() == null || !line.isMatched()) {
                return Optional.empty();
            }
            Ingredient ingredient = ingredients.get(line.getIngredientId());
            Optional<NutritionFacts> per100 = ingredient == null ? Optional.empty() : lookup.apply(ingredient, line);
            if (per100.isEmpty()) {
                return Optional.empty();
            }
            total = total.plus(NutritionFacts.ofGrams(per100.get(), line.nutritionGrams()));
        }
        return Optional.of(total);
    }

    /** "To taste" lines without an amount and zero-weight amounts (pinch). */
    private static boolean contributesNothing(RecipeIngredient line) {
        if (line.isToTaste() && line.getQuantity() == null) {
            return true;
        }
        return line.nutritionGrams() != null && line.nutritionGrams().signum() == 0;
    }
}
