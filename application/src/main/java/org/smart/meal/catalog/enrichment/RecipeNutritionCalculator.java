package org.smart.meal.catalog.enrichment;

import org.smart.meal.catalog.domain.Ingredient;
import org.smart.meal.catalog.domain.RecipeIngredient;
import org.smart.meal.nutrition.NutritionFacts;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * nutrients(portion) = Σ grams_per_portion(i) × nutrient_100(i) / 100 (docs/domain/nutrition.md).
 * The result is only produced when every line with a weight is matched and its ingredient has
 * nutrients; a partial sum would silently understate kcal.
 */
public final class RecipeNutritionCalculator {

    private RecipeNutritionCalculator() {
    }

    public static Optional<NutritionFacts> perPortion(List<RecipeIngredient> lines, Map<UUID, Ingredient> ingredients) {
        NutritionFacts total = NutritionFacts.ZERO;
        for (RecipeIngredient line : lines) {
            if (contributesNothing(line)) {
                continue;
            }
            if (line.getGramsPerPortion() == null || !line.isMatched()) {
                return Optional.empty();
            }
            Ingredient ingredient = ingredients.get(line.getIngredientId());
            Optional<NutritionFacts> per100 = ingredient == null ? Optional.empty() : ingredient.nutritionPer100g();
            if (per100.isEmpty()) {
                return Optional.empty();
            }
            total = total.plus(NutritionFacts.ofGrams(per100.get(), line.getGramsPerPortion()));
        }
        return Optional.of(total);
    }

    /** "To taste" lines without an amount and zero-weight amounts (pinch). */
    private static boolean contributesNothing(RecipeIngredient line) {
        if (line.isToTaste() && line.getQuantity() == null) {
            return true;
        }
        return line.getGramsPerPortion() != null && line.getGramsPerPortion().signum() == 0;
    }
}
