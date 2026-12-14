package org.smart.meal.planning.infrastructure;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * Cost of one portion of a recipe by the average effective price of its ingredients in Limassol
 * (docs/domain/meal-planning.md), implemented by {@link PricingMealCostEstimator}.
 */
public interface MealCostEstimator {

    /** Known portion costs in EUR; recipes without a price are absent from the map. */
    Map<UUID, BigDecimal> portionCosts(Collection<UUID> recipeIds);
}
