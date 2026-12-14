package org.smart.meal.pricing;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.smart.meal.pricing.cost.PortionCostComputation;
import org.smart.meal.pricing.cost.RecipeCostCache;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Cost of one portion of recipes by the average effective price of their ingredients in Limassol
 * (precalculated on {@link PricesUpdated}, kept in Redis). When Redis is unavailable or the cache is not filled,
 * the costs are calculated from the database (slower) and this is logged.
 */
@Service
public class RecipeCostQuery {

    private static final Logger log = LoggerFactory.getLogger(RecipeCostQuery.class);

    private final RecipeCostCache cache;
    private final PortionCostComputation computation;

    public RecipeCostQuery(RecipeCostCache cache, PortionCostComputation computation) {
        this.cache = cache;
        this.computation = computation;
    }

    /** Known portion costs in EUR; recipes without a known cost are absent from the map. */
    public Map<UUID, BigDecimal> portionCosts(Collection<UUID> recipeIds) {
        if (recipeIds.isEmpty()) {
            return Map.of();
        }
        try {
            Optional<Map<UUID, BigDecimal>> cached = cache.find(recipeIds);
            if (cached.isPresent()) {
                return cached.get();
            }
            log.info("Cache of meal costs is not filled: costs of {} recipes are calculated from the database",
                    recipeIds.size());
        } catch (DataAccessException e) {
            log.warn("Redis is unavailable ({}): costs of {} recipes are calculated from the database",
                    e.getMessage(), recipeIds.size());
        }
        return computation.portionCosts(recipeIds, computation.prices());
    }
}
