package org.smart.meal.pricing.cost;

import org.smart.meal.catalog.PortionIngredientLine;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Cost of one portion of a recipe = Σ grams of a line × price of a gram of its ingredient, rounded to cents.
 * Staples and "to taste" lines are excluded from portion cost, independently of cart availability. The cost is unknown (the recipe is
 * absent from the result) when any other line is not matched, has no weight or its ingredient has no price:
 * an underestimated cost would mislead the budget more than an unknown one.
 */
public final class RecipeCostCalculator {

    private RecipeCostCalculator() {
    }

    public static Map<UUID, BigDecimal> portionCosts(Collection<PortionIngredientLine> lines,
                                                     Map<UUID, BigDecimal> pricePerGram) {
        Map<UUID, BigDecimal> sums = new HashMap<>();
        Set<UUID> unknown = new HashSet<>();
        for (PortionIngredientLine line : lines) {
            if (line.staple() || line.toTaste()) {
                sums.putIfAbsent(line.recipeId(), BigDecimal.ZERO);
                continue;
            }
            BigDecimal price = line.ingredientId() == null ? null : pricePerGram.get(line.ingredientId());
            if (price == null || line.gramsPerPortion() == null) {
                unknown.add(line.recipeId());
                continue;
            }
            sums.merge(line.recipeId(), line.gramsPerPortion().multiply(price), BigDecimal::add);
        }
        Map<UUID, BigDecimal> costs = new HashMap<>();
        sums.forEach((recipe, sum) -> {
            if (!unknown.contains(recipe)) {
                costs.put(recipe, sum.setScale(2, RoundingMode.HALF_UP));
            }
        });
        return costs;
    }
}
