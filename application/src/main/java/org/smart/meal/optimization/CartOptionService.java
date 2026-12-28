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
import org.smart.meal.shopping.ShoppingListService;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Cart options of a shopping list, calculated on request from the positions included in the list, the current
 * prices and the user's {@code max_stores} and visit penalty (docs/domain/shopping.md). Nothing is stored:
 * prices change daily and the user includes and excludes positions, a stored result would go stale.
 */
@Service
public class CartOptionService {

    private final ShoppingListService shoppingLists;
    private final StoreOfferQuery storeOffers;
    private final UserPlanningQuery users;

    public CartOptionService(ShoppingListService shoppingLists, StoreOfferQuery storeOffers,
                             UserPlanningQuery users) {
        // Extract and load native libraries at startup, outside the user's first cart request.
        Loader.loadNativeLibraries();
        this.shoppingLists = shoppingLists;
        this.storeOffers = storeOffers;
        this.users = users;
    }

    /** @throws org.smart.meal.shopping.ShoppingListNotFoundException if the list is not the user's */
    public CartOptionsResponse options(UUID userId, UUID listId, AppLocale locale) {
        List<PurchaseItem> items = shoppingLists.purchaseItems(userId, listId, locale);
        UserPlanningProfile user = users.get(userId);
        List<UUID> ingredientIds = items.stream().map(PurchaseItem::ingredientId)
                .filter(Objects::nonNull).distinct().toList();
        StoreOffers offers = storeOffers.find(ingredientIds, locale);

        CartPlan plan = CartOptimizer.optimize(items, offers, user.maxStores(), user.visitPenaltyEur());
        List<CartOptionResponse> options = options(plan.options(), items, plan);
        return new CartOptionsResponse(listId, user.maxStores(), options, options(plan.comparison(), items, plan),
                options.isEmpty() ? missing(plan.missing(), plan) : options.getFirst().missing(), plan.searchLimited());
    }

    private static List<CartOptionResponse> options(List<CartOption> options, List<PurchaseItem> items, CartPlan plan) {
        return options.stream().map(o -> new CartOptionResponse(o.total(), o.goods(), o.storeCosts(), o.savings(),
                o.stores().stream().map(CartOptionService::store).toList(), missing(o.missingFrom(items), plan))).toList();
    }

    private static List<MissingItemResponse> missing(List<PurchaseItem> items, CartPlan plan) {
        return items.stream().map(item -> {
            var availability = plan.availability().get(item.itemId());
            return new MissingItemResponse(item.itemId(), item.name(), item.grams(),
                    availability.reason().name(), availability.stores());
        }).toList();
    }

    private static StoreCartResponse store(StoreCart cart) {
        return new StoreCartResponse(cart.store().code(), cart.store().name(), cart.store().online(), cart.goods(),
                cart.storeCost(), cart.store().feesExcluded(), cart.lines().stream().map(CartOptionService::line).toList());
    }

    private static CartLineResponse line(CartLine line) {
        return new CartLineResponse(line.item().itemId(), line.item().name(), line.item().grams(),
                line.offer().productId(), line.offer().name(), line.offer().packGrams(), line.packs(),
                line.offer().price(), line.cost(), line.offer().url());
    }
}
