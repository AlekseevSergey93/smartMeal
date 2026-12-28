package org.smart.meal.optimization.domain;

import com.google.ortools.Loader;
import org.smart.meal.identity.UserPlanningProfile;
import org.smart.meal.optimization.domain.CartPlan.Availability;
import org.smart.meal.optimization.domain.CartPlan.Availability.Reason;
import org.smart.meal.pricing.PurchaseStore;
import org.smart.meal.pricing.StoreOffer;
import org.smart.meal.pricing.StoreOffers;
import org.smart.meal.shopping.PurchaseItem;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Single-store comparisons and constrained multi-store purchases (ADR-6). */
public final class CartOptimizer {
    private static final Duration SEARCH_BUDGET = Duration.ofMillis(700);

    static {
        Loader.loadNativeLibraries();
    }

    private CartOptimizer() {
    }

    public static CartPlan optimize(List<PurchaseItem> items, StoreOffers offers, int maxStores,
                                    BigDecimal visitPenalty) {
        return optimize(items, offers, maxStores, visitPenalty, SEARCH_BUDGET);
    }

    static CartPlan optimize(List<PurchaseItem> items, StoreOffers offers, int maxStores,
                             BigDecimal visitPenalty, Duration budget) {
        if (maxStores < 1 || maxStores > UserPlanningProfile.STORE_LIMIT) {
            throw new IllegalArgumentException("maxStores must be between 1 and " + UserPlanningProfile.STORE_LIMIT);
        }
        Objects.requireNonNull(visitPenalty, "visitPenalty");
        long deadline = System.nanoTime() + budget.toNanos();
        Map<UUID, Availability> availability = new HashMap<>();
        List<StoreCart> stores = prepare(items, offers, visitPenalty, availability);
        if (stores.isEmpty()) {
            return new CartPlan(List.of(), List.of(), List.copyOf(items), availability, false);
        }

        StoreSetSearch main = new StoreSetSearch(stores, maxStores, visitPenalty, deadline);
        Set<UUID> baseline = main.singleStoreItems();
        boolean limited = main.scan();

        // Dropping items from an existing split can break minimum orders and free delivery.
        // Price exactly the single-store list again, including its own feasible stores and fees.
        StoreSetSearch comparison = null;
        if (maxStores > 1 && stores.stream().flatMap(s -> s.lines().stream())
                .anyMatch(l -> !baseline.contains(l.item().itemId()))) {
            List<StoreCart> subset = stores.stream().map(store -> StoreCart.of(store.store(), store.lines().stream()
                            .filter(l -> baseline.contains(l.item().itemId())).toList(), visitPenalty))
                    .filter(s -> !s.lines().isEmpty() && s.meetsMinimum()).toList();
            comparison = new StoreSetSearch(subset, maxStores, visitPenalty, deadline);
            limited |= comparison.scan();
        }
        // Both searches have usable results before the first potentially expensive CP-SAT call.
        limited |= main.refine();
        if (comparison != null) {
            limited |= comparison.refine();
        }

        List<CartOption> options = main.options();
        List<CartOption> sameItems = comparison != null && options.stream().anyMatch(o -> o.savings() == null)
                ? comparison.options() : List.of();
        return new CartPlan(options, sameItems, options.getFirst().missingFrom(items), availability, limited);
    }

    private static List<StoreCart> prepare(List<PurchaseItem> items, StoreOffers offers, BigDecimal visitPenalty,
                                           Map<UUID, Availability> availability) {
        Map<UUID, Map<UUID, List<StoreOffer>>> byStore = new HashMap<>();
        for (StoreOffer offer : offers.offers()) {
            byStore.computeIfAbsent(offer.storeId(), id -> new HashMap<>())
                    .computeIfAbsent(offer.ingredientId(), id -> new ArrayList<>()).add(offer);
        }
        List<StoreCart> stores = new ArrayList<>();
        Map<UUID, List<String>> eligible = new HashMap<>();
        Map<UUID, List<String>> belowMinimum = new HashMap<>();
        for (PurchaseStore store : offers.stores().stream().sorted(Comparator.comparing(PurchaseStore::code)).toList()) {
            Map<UUID, List<StoreOffer>> products = byStore.get(store.id());
            if (products == null) {
                continue;
            }
            List<CartLine> lines = new ArrayList<>();
            for (PurchaseItem item : items) {
                List<StoreOffer> choices = products.get(item.ingredientId());
                if (choices != null) {
                    PackSelector.cheapest(item, choices).ifPresentOrElse(lines::add, () ->
                            availability.put(item.itemId(), new Availability(Reason.UNKNOWN_PACK, List.of())));
                }
            }
            if (!lines.isEmpty()) {
                StoreCart cart = StoreCart.of(store, lines, visitPenalty);
                boolean feasible = cart.meetsMinimum();
                if (feasible) {
                    stores.add(cart);
                }
                for (CartLine line : lines) {
                    (feasible ? eligible : belowMinimum).computeIfAbsent(line.item().itemId(), id -> new ArrayList<>())
                            .add(store.name());
                }
            }
        }
        for (PurchaseItem item : items) {
            UUID id = item.itemId();
            if (eligible.containsKey(id)) {
                availability.put(id, new Availability(Reason.OTHER_STORES, List.copyOf(eligible.get(id))));
            } else if (belowMinimum.containsKey(id)) {
                availability.put(id, new Availability(Reason.MINIMUM_ORDER, List.copyOf(belowMinimum.get(id))));
            } else {
                availability.putIfAbsent(id, new Availability(
                        item.ingredientId() == null ? Reason.UNMATCHED : Reason.NO_OFFER, List.of()));
            }
        }
        return stores;
    }

    static long cents(BigDecimal amount) {
        return amount.movePointRight(2).longValueExact();
    }

    /** Winner for each upper bound. A four-store cart must never displace a two-store winner at limit two. */
    static final class Candidates {
        private final CartOption[] best;
        private final int[] covered;
        private final long[] costs;

        Candidates(List<StoreCart> stores, int limit) {
            best = new CartOption[limit + 1];
            covered = new int[best.length];
            costs = new long[best.length];
            for (StoreCart store : stores) {
                add(CartOption.of(List.of(store)));
            }
        }

        Set<UUID> singleStoreItems() {
            return best[1].itemIds();
        }

        boolean competitive(int size, int count, long cost) {
            // At identical coverage and price, a smaller set always wins. Two sets
            // of the same size can still be distinguished by their store codes.
            return count > covered[size] || count == covered[size] &&
                    (cost < costs[size] || cost == costs[size] && best[size].stores().size() == size);
        }

        boolean covers(int size, int count) {
            return covered[size] >= count;
        }

        void add(CartOption option) {
            int size = option.stores().size();
            int count = option.stores().stream().mapToInt(store -> store.lines().size()).sum();
            long cost = cents(option.total());
            for (int limit = size; limit < best.length; limit++) {
                if (count < covered[limit] || count == covered[limit] &&
                        (cost > costs[limit] || cost == costs[limit] && tieBreak(option, best[limit]) >= 0)) {
                    break;
                }
                covered[limit] = count;
                costs[limit] = cost;
                best[limit] = option;
            }
        }

        private static int tieBreak(CartOption a, CartOption b) {
            int size = Integer.compare(a.stores().size(), b.stores().size());
            return size != 0 ? size : codes(a).compareTo(codes(b));
        }

        private static String codes(CartOption option) {
            return option.stores().stream().map(s -> s.store().code()).collect(Collectors.joining(","));
        }

        List<CartOption> options(Set<UUID> baseline) {
            List<CartOption> options = new ArrayList<>();
            for (int i = best.length - 1; i > 0; i--) {
                CartOption option = best[i];
                if (option != best[i - 1]) {
                    BigDecimal savings = baseline.equals(option.itemIds()) ? best[1].total().subtract(option.total()) : null;
                    options.add(new CartOption(option.stores(), option.goods(), option.storeCosts(), option.total(), savings));
                }
            }
            return List.copyOf(options);
        }
    }
}
