package org.smart.meal.nutrition;

import java.util.Optional;

/**
 * Source of nutrient data per 100 g of food (USDA FoodData Central).
 * <p>
 * Throws {@link FoodDataUnavailableException} when the source cannot be queried (rate limit,
 * network or server errors) so callers can stop a batch instead of recording wrong data.
 */
public interface FoodNutrientsSource {

    Optional<FoodNutrients> findById(String sourceId);

    /** Best match for a free-text query, restricted to generic (non-branded) foods. */
    Optional<FoodNutrients> search(String query);
}
