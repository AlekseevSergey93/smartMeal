package org.smart.meal.optimization;

import com.google.ortools.Loader;
import org.smart.meal.i18n.AppLocale;
import org.smart.meal.identity.UserPlanningProfile;
import org.smart.meal.identity.UserPlanningQuery;
import org.smart.meal.optimization.domain.CartLine;
import org.smart.meal.optimization.domain.CartOption;
import org.smart.meal.optimization.domain.CartOptimizer;
import org.smart.meal.optimization.domain.CartPlan;
import org.smart.meal.optimization.domain.StoreCart;
import org.smart.meal.pricing.StoreOfferQuery;
import org.smart.meal.pricing.StoreOffers;
import org.smart.meal.shopping.PurchaseItem;
import org.smart.meal.shopping.ShoppingListNotFoundException;
import org.smart.meal.shopping.ShoppingListService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Cart options of a shopping list, calculated on request from the positions included in the list, the current
 * prices and the user's {@code max_stores} and visit penalty (docs/domain/shopping.md). Only explicit product
 * choices are persisted. Prices, pack counts and fees are recalculated on each request.
 */
@Service
public class CartOptionService {

    private final ShoppingListService shoppingLists;
    private final StoreOfferQuery storeOffers;
    private final UserPlanningQuery users;
    private final JdbcTemplate jdbc;

    public CartOptionService(ShoppingListService shoppingLists, StoreOfferQuery storeOffers,
                             UserPlanningQuery users, JdbcTemplate jdbc) {
        // Extract and load native libraries at startup, outside the user's first cart request.
        Loader.loadNativeLibraries();
        this.shoppingLists = shoppingLists;
        this.storeOffers = storeOffers;
        this.users = users;
        this.jdbc = jdbc;
    }

    @Transactional
    public CartOptionsResponse choose(UUID userId, UUID listId, UUID itemId, UUID productId, AppLocale locale) {
        List<PurchaseItem> items = shoppingLists.purchaseItems(userId, listId, locale);
        if (items.stream().noneMatch(item -> item.itemId().equals(itemId))) {
            throw new ShoppingListNotFoundException("Shopping list item not found");
        }
        return calculate(userId, listId, locale, items, itemId, productId);
    }

    /** @throws org.smart.meal.shopping.ShoppingListNotFoundException if the list is not the user's */
    public CartOptionsResponse options(UUID userId, UUID listId, AppLocale locale) {
        List<PurchaseItem> items = shoppingLists.purchaseItems(userId, listId, locale);
        return calculate(userId, listId, locale, items, null, null);
    }

    private CartOptionsResponse calculate(UUID userId, UUID listId, AppLocale locale, List<PurchaseItem> items,
                                          UUID changedItem, UUID productId) {
        UserPlanningProfile user = users.get(userId);
        List<UUID> ingredientIds = items.stream().map(PurchaseItem::ingredientId)
                .filter(Objects::nonNull).distinct().toList();
        StoreOffers offers = storeOffers.find(ingredientIds, locale);

        Map<UUID, UUID> saved = new HashMap<>();
        jdbc.query("""
                SELECT c.item_id, c.product_id FROM shopping_product_choice c
                JOIN shopping_item i ON i.id = c.item_id WHERE i.list_id = ? AND i.include
                """, rs -> {
            saved.put(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class));
        }, listId);
        if (changedItem != null) {
            if (productId == null) saved.remove(changedItem);
            else saved.put(changedItem, productId);
        }
        CartChoices choices = new CartChoices(items, offers, saved, user.wineTier());
        if (productId != null && choices.selections().stream()
                .noneMatch(s -> s.shoppingItemId().equals(changedItem) && s.available())) {
            throw new InvalidProductChoice();
        }
        CartPlan plan = CartOptimizer.optimize(items, choices.candidates(), user.maxStores(), user.visitPenaltyEur());
        if (changedItem != null) {
            if (productId == null) {
                jdbc.update("DELETE FROM shopping_product_choice WHERE item_id = ?", changedItem);
            } else {
                jdbc.update("""
                        INSERT INTO shopping_product_choice(item_id, product_id) VALUES (?, ?)
                        ON CONFLICT (item_id) DO UPDATE SET product_id = excluded.product_id
                        """, changedItem, productId);
            }
        }
        List<CartOptionResponse> options = options(plan.options(), items, plan, choices);
        return new CartOptionsResponse(listId, user.maxStores(), options, options(plan.comparison(), items, plan, choices),
                options.isEmpty() ? missing(plan.missing(), plan) : options.getFirst().missing(),
                plan.searchLimited(), choices.selections());
    }

    private static List<CartOptionResponse> options(List<CartOption> options, List<PurchaseItem> items,
                                                    CartPlan plan, CartChoices choices) {
        return options.stream().map(o -> new CartOptionResponse(o.total(), o.goods(), o.storeCosts(), o.savings(),
                o.stores().stream().map(s -> store(s, choices)).toList(), missing(o.missingFrom(items), plan))).toList();
    }

    private static List<MissingItemResponse> missing(List<PurchaseItem> items, CartPlan plan) {
        return items.stream().map(item -> {
            var availability = plan.availability().get(item.itemId());
            return new MissingItemResponse(item.itemId(), item.name(), item.grams(),
                    availability.reason().name(), availability.stores());
        }).toList();
    }

    private static StoreCartResponse store(StoreCart cart, CartChoices choices) {
        return new StoreCartResponse(cart.store().code(), cart.store().name(), cart.store().online(), cart.goods(),
                cart.storeCost(), cart.store().feesExcluded(), cart.lines().stream().map(l -> line(l, choices)).toList());
    }

    private static CartLineResponse line(CartLine line, CartChoices choices) {
        BigDecimal ml = line.offer().packMl();
        BigDecimal weight = line.offer().packGrams();
        BigDecimal grams = line.item().grams();
        boolean measured = grams != null && grams.signum() > 0 && weight != null && weight.signum() > 0;
        BigDecimal needed = measured && ml != null ? grams.multiply(ml).divide(weight, 2, RoundingMode.HALF_UP) : null;
        BigDecimal left = needed == null ? null : ml.multiply(BigDecimal.valueOf(line.packs())).subtract(needed);
        BigDecimal used = measured ? grams.multiply(line.offer().price()).divide(weight, 2, RoundingMode.HALF_UP) : null;
        return new CartLineResponse(line.item().itemId(), line.item().name(), line.item().grams(),
                line.offer().productId(), line.offer().name(), line.offer().packGrams(), line.packs(),
                line.offer().price(), line.cost(), line.offer().url(), ml, needed, used, left,
                choices.alternatives(line));
    }
}
