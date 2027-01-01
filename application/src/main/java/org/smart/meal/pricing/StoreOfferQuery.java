package org.smart.meal.pricing;

import org.smart.meal.catalog.IngredientMeasure;
import org.smart.meal.catalog.IngredientQueryService;
import org.smart.meal.i18n.AppLocale;
import org.smart.meal.pricing.cost.IngredientPriceCalculator;
import org.smart.meal.pricing.domain.EffectivePrice;
import org.smart.meal.pricing.domain.Pack;
import org.smart.meal.pricing.domain.PackParser;
import org.smart.meal.pricing.domain.PackUnit;
import org.smart.meal.pricing.domain.WineSelection;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Supplies the cart optimizer with enabled stores and their offers for the requested ingredients,
 * including today's price and pack size in grams.
 */
@Service
@Transactional(readOnly = true)
public class StoreOfferQuery {

    private static final String PURCHASE_STORES = """
            SELECT id, code, name, type, delivery_fee, free_delivery_from, min_order, fees_excluded
            FROM store
            WHERE enabled
            ORDER BY code
            """;

    /** Same usability rule as meal costs: matched (automatically or by a person), on sale, store enabled. */
    private static final String OFFERS = """
            SELECT p.id, p.store_id, p.ingredient_id, p.url, p.pack_qty, p.pack_unit,
                   CASE WHEN s.wolt_slug IS NOT NULL THEN p.name_original END AS wolt_name, p.regular_price,
                   p.promo_price, p.promo_until, COALESCE(i.name, p.name_en, p.name_original) AS name
            FROM store_product p
            JOIN store s ON s.id = p.store_id
            LEFT JOIN store_product_i18n i ON i.store_product_id = p.id AND i.locale = :locale
            WHERE s.enabled
              AND NOT p.is_deleted AND p.available
              AND p.ingredient_id IN (:ingredients)
              AND p.match_status IN ('AUTO', 'CONFIRMED')
            ORDER BY p.id
            """;

    private final NamedParameterJdbcTemplate jdbc;
    private final IngredientQueryService ingredients;

    public StoreOfferQuery(NamedParameterJdbcTemplate jdbc, IngredientQueryService ingredients) {
        this.jdbc = jdbc;
        this.ingredients = ingredients;
    }

    public StoreOffers find(Collection<UUID> ingredientIds, AppLocale locale) {
        List<PurchaseStore> stores = jdbc.query(PURCHASE_STORES, (rs, row) -> new PurchaseStore(
                rs.getObject("id", UUID.class),
                rs.getString("code"),
                rs.getString("name"),
                "ONLINE".equals(rs.getString("type")),
                rs.getBigDecimal("delivery_fee"),
                rs.getBigDecimal("free_delivery_from"),
                rs.getBigDecimal("min_order"), rs.getBoolean("fees_excluded")));
        if (ingredientIds.isEmpty() || stores.isEmpty()) {
            return new StoreOffers(stores, List.of());
        }
        Map<UUID, IngredientMeasure> measures = ingredients.findMeasures(ingredientIds, AppLocale.BASE).stream()
                .collect(Collectors.toMap(IngredientMeasure::id, Function.identity()));
        LocalDate today = LocalDate.now();
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("locale", locale.code())
                .addValue("ingredients", List.copyOf(ingredientIds));
        List<StoreOffer> offers = jdbc.query(OFFERS, params, (rs, row) -> {
            UUID ingredientId = rs.getObject("ingredient_id", UUID.class);
            BigDecimal packQty = rs.getBigDecimal("pack_qty");
            Pack pack = packQty == null ? null : new Pack(packQty, PackUnit.valueOf(rs.getString("pack_unit")));
            IngredientMeasure measure = measures.get(ingredientId);
            pack = PackParser.forPricing(pack, rs.getString("wolt_name"));
            BigDecimal price = EffectivePrice.of(rs.getBigDecimal("regular_price"), rs.getBigDecimal("promo_price"),
                    rs.getObject("promo_until", LocalDate.class), today);
            boolean dryWine = measure != null && WineSelection.dry(measure.code());
            var tier = dryWine ? WineSelection.tier(price, pack) : null;
            // A promotion may expire between two synchronizations.
            if (dryWine && tier == null) return null;
            return new StoreOffer(
                    rs.getObject("id", UUID.class),
                    rs.getObject("store_id", UUID.class),
                    ingredientId,
                    rs.getString("name"),
                    measure == null ? null : IngredientPriceCalculator.packGrams(pack, measure),
                    price, rs.getString("url"),
                    pack != null && pack.unit() == PackUnit.ML ? pack.qty() : null, tier);
        });
        offers.removeIf(Objects::isNull);
        return new StoreOffers(stores, offers);
    }
}
