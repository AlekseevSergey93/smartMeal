package org.smart.meal.pricing.cost;

import org.smart.meal.catalog.IngredientMeasure;
import org.smart.meal.catalog.IngredientQueryService;
import org.smart.meal.catalog.RecipeIngredientQuery;
import org.smart.meal.i18n.AppLocale;
import org.smart.meal.pricing.domain.Pack;
import org.smart.meal.pricing.domain.PackParser;
import org.smart.meal.pricing.domain.PackUnit;
import org.smart.meal.pricing.domain.WineSelection;
import org.smart.meal.pricing.domain.EffectivePrice;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Portion costs straight from the database: usable products → price of a gram of each ingredient → cost of the
 * ingredient lines of recipes. Used by the recalculation (to fill the cache) and by {@code RecipeCostQuery} when
 * the cache cannot be read.
 */
@Component
public class PortionCostComputation {

    /** Recipes are costed in batches to keep the loaded ingredient lines small. */
    static final int BATCH = 1000;

    /** Products that count as their ingredient: matched (automatically or by a person), on sale, store enabled. */
    private static final String USABLE_PRODUCTS = """
            SELECT p.ingredient_id, p.pack_qty, p.pack_unit,
                   CASE WHEN s.wolt_slug IS NOT NULL THEN p.name_original END AS wolt_name,
                   p.regular_price, p.promo_price, p.promo_until
            FROM store_product p
            JOIN store s ON s.id = p.store_id
            WHERE s.enabled
              AND NOT p.is_deleted AND p.available
              AND p.ingredient_id IS NOT NULL
              AND p.match_status IN ('AUTO', 'CONFIRMED')
            """;

    private final JdbcTemplate jdbc;
    private final IngredientQueryService ingredients;
    private final RecipeIngredientQuery recipeIngredients;

    public PortionCostComputation(JdbcTemplate jdbc, IngredientQueryService ingredients,
                                  RecipeIngredientQuery recipeIngredients) {
        this.jdbc = jdbc;
        this.ingredients = ingredients;
        this.recipeIngredients = recipeIngredients;
    }

    /** Current prices: ingredients with a usable product and the price of a gram where it can be derived. */
    public Prices prices() {
        List<PricedProduct> products = jdbc.query(USABLE_PRODUCTS, (rs, row) -> new PricedProduct(
                rs.getObject("ingredient_id", UUID.class),
                PackParser.forPricing(rs.getBigDecimal("pack_qty") == null ? null
                        : new Pack(rs.getBigDecimal("pack_qty"), PackUnit.valueOf(rs.getString("pack_unit"))),
                        rs.getString("wolt_name")),
                rs.getBigDecimal("regular_price"),
                rs.getBigDecimal("promo_price"),
                rs.getObject("promo_until", LocalDate.class)));
        Set<UUID> ingredientIds = products.stream().map(PricedProduct::ingredientId).collect(Collectors.toSet());
        Map<UUID, IngredientMeasure> measures = ingredients.findMeasures(ingredientIds, AppLocale.BASE).stream()
                .collect(Collectors.toMap(IngredientMeasure::id, Function.identity()));
        LocalDate today = LocalDate.now();
        products.removeIf(p -> {
            IngredientMeasure measure = measures.get(p.ingredientId());
            return measure != null && WineSelection.dry(measure.code()) && WineSelection.tier(
                    EffectivePrice.of(p.regularPrice(), p.promoPrice(), p.promoUntil(), today), p.pack()) == null;
        });
        Set<UUID> available = products.stream().map(PricedProduct::ingredientId).collect(Collectors.toSet());
        return new Prices(available, IngredientPriceCalculator.pricePerGram(products, measures, today));
    }

    /** Known portion costs of the given recipes. */
    public Map<UUID, BigDecimal> portionCosts(Collection<UUID> recipeIds, Prices prices) {
        if (recipeIds.isEmpty() || prices.pricePerGram().isEmpty()) {
            return Map.of();
        }
        List<UUID> ids = List.copyOf(recipeIds);
        Map<UUID, BigDecimal> costs = new HashMap<>();
        for (int from = 0; from < ids.size(); from += BATCH) {
            List<UUID> batch = ids.subList(from, Math.min(from + BATCH, ids.size()));
            costs.putAll(RecipeCostCalculator.portionCosts(recipeIngredients.portionLines(batch), prices.pricePerGram()));
        }
        return costs;
    }

    /**
     * @param available    ingredients with at least one usable product (availability)
     * @param pricePerGram EUR per gram, for ingredients whose pack can be converted to grams
     */
    public record Prices(Set<UUID> available, Map<UUID, BigDecimal> pricePerGram) {
    }
}
