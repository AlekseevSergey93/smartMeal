package org.smart.meal.pricing.cost;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Portion costs of recipes in Redis: one hash {@value #KEY} (field — recipe id, value — EUR) plus the field
 * {@value #CALCULATED_AT} marking a filled cache, so "no cost" (a recipe without a field) differs from "nothing
 * calculated" (no hash, e.g. Redis restarted without data). The hash is replaced as a whole: a new hash is written
 * under a temporary key and renamed over the old one, so readers never see a half-recalculated state.
 */
@Component
public class RecipeCostCache {

    static final String KEY = "smartmeal:pricing:recipe-portion-cost";
    static final String CALCULATED_AT = "calculated-at";

    private final StringRedisTemplate redis;

    public RecipeCostCache(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public void replaceAll(Map<UUID, BigDecimal> costs) {
        String staging = KEY + ":staging:" + UUID.randomUUID();
        Map<String, String> fields = new HashMap<>(costs.size() * 2 + 1);
        costs.forEach((recipe, cost) -> fields.put(recipe.toString(), cost.toPlainString()));
        fields.put(CALCULATED_AT, Instant.now().toString());
        redis.opsForHash().putAll(staging, fields);
        redis.rename(staging, KEY);
    }

    /**
     * Known costs of the given recipes; empty when the cache is not filled (never calculated, Redis restarted
     * without data). Redis errors are thrown as {@link org.springframework.dao.DataAccessException}.
     */
    public Optional<Map<UUID, BigDecimal>> find(Collection<UUID> recipeIds) {
        List<UUID> ids = List.copyOf(recipeIds);
        List<Object> fields = new ArrayList<>(ids.size() + 1);
        fields.add(CALCULATED_AT);
        ids.forEach(id -> fields.add(id.toString()));
        List<Object> values = redis.opsForHash().multiGet(KEY, fields);
        if (values.get(0) == null) {
            return Optional.empty();
        }
        Map<UUID, BigDecimal> costs = new HashMap<>();
        for (int i = 0; i < ids.size(); i++) {
            Object value = values.get(i + 1);
            if (value != null) {
                costs.put(ids.get(i), new BigDecimal((String) value));
            }
        }
        return Optional.of(costs);
    }
}
