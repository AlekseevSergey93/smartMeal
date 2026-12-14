package org.smart.meal.planning.infrastructure;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * Prices are not collected yet (pricing, phase 5): every cost is unknown, so the budget is stored
 * but does not affect the generation.
 */
@Component
class UnknownMealCostEstimator implements MealCostEstimator {

    @Override
    public Map<UUID, BigDecimal> portionCosts(Collection<UUID> recipeIds) {
        return Map.of();
    }
}
