package org.smart.meal.pricing.cost;

import org.smart.meal.catalog.RecipeAvailabilityService;
import org.smart.meal.catalog.RecipeIngredientQuery;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Values derived from prices, recalculated on {@link org.smart.meal.pricing.PricesUpdated}: availability score
 * of recipes (ingredients with a usable product in an enabled store) and portion costs of plannable recipes
 * (Redis cache).
 */
@Service
public class PriceRecalculationService {

    private final ReentrantLock lock = new ReentrantLock();
    private final PortionCostComputation computation;
    private final RecipeIngredientQuery recipeIngredients;
    private final RecipeAvailabilityService availability;
    private final RecipeCostCache costs;

    public PriceRecalculationService(PortionCostComputation computation, RecipeIngredientQuery recipeIngredients,
                                     RecipeAvailabilityService availability, RecipeCostCache costs) {
        this.computation = computation;
        this.recipeIngredients = recipeIngredients;
        this.availability = availability;
        this.costs = costs;
    }

    /**
     * Runs are serialized: concurrent runs after syncs of several stores would update the same recipes
     * (availability) in different order and deadlock (single instance, see {@code ProductEnrichmentService}).
     * A failure to write the cache is thrown: the event publication stays incomplete and is delivered again,
     * meanwhile readers calculate costs from the database.
     */
    public Result recalculate() {
        lock.lock();
        try {
            PortionCostComputation.Prices prices = computation.prices();
            int scored = availability.updateScores(prices.available(), prices.pricePerGram().keySet());
            Map<UUID, BigDecimal> portionCosts = computation.portionCosts(recipeIngredients.plannableRecipeIds(), prices);
            costs.replaceAll(portionCosts);
            return new Result(prices.pricePerGram().size(), scored, portionCosts.size());
        } finally {
            lock.unlock();
        }
    }

    /**
     * @param pricedIngredients ingredients with a known price per gram
     * @param recipesScored     recipes whose availability score changed
     * @param recipesCosted     recipes with a known portion cost
     */
    public record Result(int pricedIngredients, int recipesScored, int recipesCosted) {
    }
}
