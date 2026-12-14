package org.smart.meal.nutrition.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import org.smart.meal.nutrition.FoodNutrients;
import org.smart.meal.nutrition.NutritionFacts;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Maps FDC food JSON to {@link FoodNutrients}. Supports both shapes returned by the API:
 * search results ({@code nutrientId}/{@code value}) and food details ({@code nutrient.id}/{@code amount}).
 * FDC values are per 100 g.
 */
final class FdcNutrientMapper {

    // FDC nutrient ids
    private static final int ENERGY_KCAL = 1008;
    private static final int ENERGY_ATWATER_GENERAL = 2047;
    private static final int ENERGY_ATWATER_SPECIFIC = 2048;
    private static final int PROTEIN = 1003;
    private static final int FAT = 1004;
    private static final int CARBS = 1005;
    private static final int FIBER = 1079;
    private static final int SUGARS_TOTAL = 2000;
    private static final int SUGARS_NLEA = 1063;
    private static final int SODIUM_MG = 1093;

    /** salt (g) = sodium (mg) × 2.5 / 1000 */
    private static final BigDecimal SODIUM_MG_TO_SALT_G = new BigDecimal("0.0025");

    private FdcNutrientMapper() {
    }

    /** Returns empty when the food has no energy value (cannot be used for kcal calculation). */
    static Optional<FoodNutrients> map(JsonNode food) {
        Map<Integer, BigDecimal> values = new HashMap<>();
        for (JsonNode n : food.path("foodNutrients")) {
            int id = n.has("nutrientId") ? n.path("nutrientId").asInt() : n.path("nutrient").path("id").asInt();
            JsonNode value = n.has("value") ? n.get("value") : n.get("amount");
            if (id != 0 && value != null && value.isNumber()) {
                values.putIfAbsent(id, value.decimalValue());
            }
        }

        BigDecimal kcal = first(values, ENERGY_KCAL, ENERGY_ATWATER_GENERAL, ENERGY_ATWATER_SPECIFIC);
        if (kcal == null) {
            return Optional.empty();
        }
        BigDecimal sodium = values.getOrDefault(SODIUM_MG, BigDecimal.ZERO);
        NutritionFacts per100g = new NutritionFacts(
                kcal,
                values.getOrDefault(PROTEIN, BigDecimal.ZERO),
                values.getOrDefault(FAT, BigDecimal.ZERO),
                values.getOrDefault(CARBS, BigDecimal.ZERO),
                values.getOrDefault(FIBER, BigDecimal.ZERO),
                orZero(first(values, SUGARS_TOTAL, SUGARS_NLEA)),
                sodium.multiply(SODIUM_MG_TO_SALT_G).setScale(3, RoundingMode.HALF_UP));
        return Optional.of(new FoodNutrients(food.path("fdcId").asText(), food.path("description").asText(), per100g));
    }

    private static BigDecimal first(Map<Integer, BigDecimal> values, int... ids) {
        for (int id : ids) {
            if (values.containsKey(id)) {
                return values.get(id);
            }
        }
        return null;
    }

    private static BigDecimal orZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }
}
