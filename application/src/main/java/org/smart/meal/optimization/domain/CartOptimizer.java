package org.smart.meal.optimization.domain;

import com.google.ortools.Loader;
import org.smart.meal.identity.UserPlanningProfile;
import org.smart.meal.pricing.PurchaseStore;
import org.smart.meal.pricing.StoreOffer;
import org.smart.meal.pricing.StoreOffers;
import org.smart.meal.shopping.PurchaseItem;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Single-store comparisons and constrained multi-store purchases (ADR-6). */
public final class CartOptimizer {
    public static final int MAX_OPTIONS = 3;
    private static final Duration SEARCH_BUDGET = Duration.ofMillis(700);

    private static final Comparator<CartOption> CHEAPEST = Comparator.comparing(CartOption::total)
            .thenComparing(o -> o.stores().size())
            .thenComparing(o -> o.stores().stream().map(s -> s.store().code()).collect(Collectors.joining(",")));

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

        // One cheapest pack selection per item and store. Keep the IDs before filtering by minimum
        // order so an unreachable minimum cannot turn an incomplete cart into a full one.
        Map<UUID, Map<UUID, List<StoreOffer>>> byStore = new HashMap<>();
        for (StoreOffer offer : offers.offers()) {
            byStore.computeIfAbsent(offer.storeId(), id -> new HashMap<>())
                    .computeIfAbsent(offer.ingredientId(), id -> new ArrayList<>()).add(offer);
        }
        Set<UUID> buyable = new HashSet<>();
        List<StoreCart> stores = new ArrayList<>();
        for (PurchaseStore store : offers.stores().stream().sorted(Comparator.comparing(PurchaseStore::code)).toList()) {
            Map<UUID, List<StoreOffer>> products = byStore.get(store.id());
            if (products == null) {
                continue;
            }
            List<CartLine> lines = new ArrayList<>();
            for (PurchaseItem item : items) {
                List<StoreOffer> choices = products.get(item.ingredientId());
                if (choices != null) {
                    PackSelector.cheapest(item, choices).ifPresent(line -> {
                        buyable.add(item.itemId());
                        lines.add(line);
                    });
                }
            }
            if (!lines.isEmpty()) {
                StoreCart cart = StoreCart.of(store, lines, visitPenalty);
                if (!store.online() || store.minOrder() == null || cart.goods().compareTo(store.minOrder()) >= 0) {
                    stores.add(cart);
                }
            }
        }

        // A single-store comparison is independent of the time spent searching for splits.
        Candidates candidates = new Candidates(buyable.size());
        for (StoreCart store : stores) {
            candidates.add(CartOption.of(List.of(store)));
        }
        candidates.finishSingles();
        int limit = Math.min(maxStores, Math.min(stores.size(), buyable.size()));
        boolean limited = limit >= 2 && new StoreSetSearch(stores, limit, visitPenalty, candidates, deadline).run();

        if (candidates.covered < buyable.size() && !candidates.best.isEmpty()) {
            CartOption partial = candidates.best.getFirst();
            Set<UUID> included = partial.stores().stream().flatMap(store -> store.lines().stream())
                    .map(line -> line.item().itemId()).collect(Collectors.toSet());
            return new CartPlan(List.of(partial), missing(items, included), limited);
        }
        return new CartPlan(candidates.withSavings(), missing(items, buyable), limited);
    }

    private static List<PurchaseItem> missing(List<PurchaseItem> items, Set<UUID> included) {
        return items.stream().filter(item -> !included.contains(item.itemId())).toList();
    }

    static long cents(BigDecimal amount) {
        return amount.movePointRight(2).longValueExact();
    }

    /** At most three full options (one reserved for the baseline), or one partial option. */
    static final class Candidates {
        private final int required;
        private final List<CartOption> best = new ArrayList<>();
        private CartOption baseline;
        private int covered;
        private long ceiling = Long.MAX_VALUE;

        Candidates(int required) {
            this.required = required;
        }

        void finishSingles() {
            if (!best.isEmpty() && covered == required) {
                baseline = best.getFirst();
                ceiling = cents(baseline.total()) - 1;
            }
        }

        boolean competitive(int count, long cost) {
            return count > covered || count == covered && cost <= ceiling;
        }

        boolean covers(int count) {
            return covered >= count;
        }

        void add(CartOption option) {
            int count = option.stores().stream().mapToInt(store -> store.lines().size()).sum();
            if (!competitive(count, cents(option.total()))) {
                return;
            }
            if (count > covered) {
                covered = count;
                best.clear();
                ceiling = Long.MAX_VALUE;
            }
            // CP-SAT may improve a previously found allocation for the same stores.
            for (int i = 0; i < best.size(); i++) {
                CartOption previous = best.get(i);
                if (sameStores(previous, option)) {
                    if (previous.total().compareTo(option.total()) <= 0) {
                        return;
                    }
                    best.remove(i);
                    break;
                }
            }
            best.add(option);
            best.sort(CHEAPEST);
            int capacity = count < required ? 1 : MAX_OPTIONS;
            if (best.size() > capacity) {
                // Splits must be cheaper than baseline, which always keeps its place.
                int last = best.size() - 1;
                best.remove(best.getLast() == baseline ? last - 1 : last);
            }
            if (baseline != null) {
                ceiling = Math.min(cents(baseline.total()) - 1,
                        best.size() == MAX_OPTIONS ? cents(best.get(MAX_OPTIONS - 2).total()) : Long.MAX_VALUE);
            } else if (best.size() == capacity) {
                ceiling = cents(best.getLast().total());
            }
        }

        private boolean sameStores(CartOption a, CartOption b) {
            if (a.stores().size() != b.stores().size()) {
                return false;
            }
            for (int i = 0; i < a.stores().size(); i++) {
                if (!a.stores().get(i).store().id().equals(b.stores().get(i).store().id())) {
                    return false;
                }
            }
            return true;
        }

        List<CartOption> withSavings() {
            return best.stream().map(o -> new CartOption(o.stores(), o.goods(), o.storeCosts(), o.total(),
                    baseline == null ? null : baseline.total().subtract(o.total()))).toList();
        }
    }
}
