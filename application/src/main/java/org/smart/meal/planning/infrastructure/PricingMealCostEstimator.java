package org.smart.meal.planning.infrastructure;

import org.smart.meal.pricing.RecipeCostQuery;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * Portion costs from pricing: precalculated by the average effective price of ingredients in Limassol.
 * Recipes without a known cost are absent, the budget then does not affect their evaluation.
 */
@Component
class PricingMealCostEstimator implements MealCostEstimator {

    private final RecipeCostQuery costs;

    PricingMealCostEstimator(RecipeCostQuery costs) {
        this.costs = costs;
    }

    @Override
    public Map<UUID, BigDecimal> portionCosts(Collection<UUID> recipeIds) {
        return costs.portionCosts(recipeIds);
    }
}
