package org.smart.meal.optimization.domain;

import org.smart.meal.pricing.PurchaseStore;
import org.smart.meal.pricing.StoreOffer;
import org.smart.meal.pricing.StoreOffers;
import org.smart.meal.shopping.PurchaseItem;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * Exact search over the sets of stores (ADR-6, docs/domain/shopping.md):
 * <pre>
 * min  Σ goods + Σ store_cost(s) over the used stores
 * store_cost(s) = online: delivery_fee, unless the order reaches free_delivery_from; offline: visit penalty
 * subject to: order ≥ min_order (online); |stores| ≤ max_stores
 * </pre>
 * Every set of at most {@code maxStores} stores is tried (C(10, ≤2) = 55 sets for 10 stores, 1023 at most).
 * Within a set each position goes to the store where its packs are cheapest; every store must get something
 * and reach its minimum order. If no set covers all buyable positions, return one partial cart covering
 * the most positions, without comparing savings between different shopping lists.
 * The fixed store cost is what keeps a €0.50 spice from making a separate order.
 * <p>
 * Simplification: positions are not moved to a dearer store of the set to reach its free delivery threshold or
 * minimum order; such a set is costed with the delivery fee or is invalid.
 * <p>
 * Pure code without the database and Spring.
 */
public final class CartOptimizer {

    /** At most this many options are offered. */
    public static final int MAX_OPTIONS = 3;

    private static final Comparator<CartOption> CHEAPEST = Comparator.comparing(CartOption::total)
            .thenComparing(o -> o.stores().size())
            .thenComparing(o -> o.stores().stream().map(s -> s.store().code()).collect(Collectors.joining(",")));

    private CartOptimizer() {
    }

    /**
     * @param maxStores    the user's limit on stores in one purchase, at least 1
     * @param visitPenalty cost of visiting one offline store, EUR
     */
    public static CartPlan optimize(List<PurchaseItem> items, StoreOffers offers, int maxStores,
                                    BigDecimal visitPenalty) {
        if (maxStores < 1) {
            throw new IllegalArgumentException("maxStores must be at least 1: " + maxStores);
        }
        Objects.requireNonNull(visitPenalty, "visitPenalty");
        Set<UUID> sellingStores = offers.offers().stream().map(StoreOffer::storeId).collect(Collectors.toSet());
        List<PurchaseStore> stores = offers.stores().stream()
                .filter(store -> sellingStores.contains(store.id()))
                .sorted(Comparator.comparing(PurchaseStore::code)).toList();

        // cheapest line of every position in every store; positions sold nowhere are missing
        Map<UUID, Map<UUID, List<StoreOffer>>> offersByIngredientAndStore = new HashMap<>();
        for (StoreOffer offer : offers.offers()) {
            offersByIngredientAndStore.computeIfAbsent(offer.ingredientId(), id -> new HashMap<>())
                    .computeIfAbsent(offer.storeId(), id -> new ArrayList<>()).add(offer);
        }
        List<PurchaseItem> buyable = new ArrayList<>();
        List<PurchaseItem> missing = new ArrayList<>();
        List<CartLine[]> lines = new ArrayList<>(); // [position][store]
        for (PurchaseItem item : items) {
            Map<UUID, List<StoreOffer>> byStore = item.ingredientId() == null ? Map.of()
                    : offersByIngredientAndStore.getOrDefault(item.ingredientId(), Map.of());
            CartLine[] row = new CartLine[stores.size()];
            boolean sold = false;
            for (int s = 0; s < stores.size(); s++) {
                Optional<CartLine> line = PackSelector.cheapest(item, byStore.getOrDefault(stores.get(s).id(), List.of()));
                row[s] = line.orElse(null);
                sold |= line.isPresent();
            }
            if (sold) {
                buyable.add(item);
                lines.add(row);
            } else {
                missing.add(item);
            }
        }
        if (buyable.isEmpty()) {
            return new CartPlan(List.of(), missing);
        }

        Candidates candidates = new Candidates(buyable.size());
        int limit = Math.min(maxStores, stores.size());
        combinations(stores.size(), limit, new int[limit], 0, 0, subset ->
                cost(subset, stores, lines, visitPenalty).ifPresent(candidates::add));
        if (!candidates.full.isEmpty() || candidates.partial == null) {
            return new CartPlan(best(candidates.full), missing);
        }
        CartOption partial = candidates.partial;
        Set<UUID> included = partial.stores().stream().flatMap(store -> store.lines().stream())
                .map(line -> line.item().itemId()).collect(Collectors.toSet());
        return new CartPlan(List.of(partial), items.stream().filter(i -> !included.contains(i.itemId())).toList());
    }

    private static final class Candidates {
        private final int required;
        private final List<CartOption> full = new ArrayList<>();
        private CartOption partial;
        private int covered;

        private Candidates(int required) {
            this.required = required;
        }

        private void add(CartOption option) {
            int count = option.stores().stream().mapToInt(store -> store.lines().size()).sum();
            if (count == required) {
                full.add(option);
            } else if (full.isEmpty() && (partial == null || count > covered
                    || count == covered && CHEAPEST.compare(option, partial) < 0)) {
                partial = option;
                covered = count;
            }
        }
    }

    // ------------------------------------------------------------------------------------------------

    /** Every non-empty subset of {@code 0..n-1} of size ≤ {@code limit}, as sorted indexes. */
    private static void combinations(int n, int limit, int[] chosen, int size, int from,
                                     Consumer<int[]> consumer) {
        if (size > 0) {
            consumer.accept(Arrays.copyOf(chosen, size));
        }
        if (size == limit) {
            return;
        }
        for (int i = from; i < n; i++) {
            chosen[size] = i;
            combinations(n, limit, chosen, size + 1, i + 1, consumer);
        }
    }

    private static Optional<CartOption> cost(int[] subset, List<PurchaseStore> stores, List<CartLine[]> lines,
                                             BigDecimal visitPenalty) {
        List<List<CartLine>> byStore = new ArrayList<>();
        for (int ignored : subset) {
            byStore.add(new ArrayList<>());
        }
        for (CartLine[] row : lines) {
            int cheapest = -1;
            for (int k = 0; k < subset.length; k++) {
                CartLine line = row[subset[k]];
                if (line != null && (cheapest < 0 || line.cost().compareTo(row[subset[cheapest]].cost()) < 0)) {
                    cheapest = k;
                }
            }
            if (cheapest < 0) {
                continue; // still useful if no set covers every position
            }
            byStore.get(cheapest).add(row[subset[cheapest]]);
        }

        List<StoreCart> carts = new ArrayList<>();
        BigDecimal goods = BigDecimal.ZERO;
        BigDecimal storeCosts = BigDecimal.ZERO;
        for (int k = 0; k < subset.length; k++) {
            List<CartLine> storeLines = byStore.get(k);
            if (storeLines.isEmpty()) {
                return Optional.empty(); // the same as the set without this store, only dearer
            }
            PurchaseStore store = stores.get(subset[k]);
            BigDecimal storeGoods = money(storeLines.stream().map(CartLine::cost).reduce(BigDecimal.ZERO, BigDecimal::add));
            if (store.online() && store.minOrder() != null && storeGoods.compareTo(store.minOrder()) < 0) {
                return Optional.empty();
            }
            BigDecimal storeCost = money(storeCost(store, storeGoods, visitPenalty));
            carts.add(new StoreCart(store, storeLines, storeGoods, storeCost));
            goods = goods.add(storeGoods);
            storeCosts = storeCosts.add(storeCost);
        }
        return Optional.of(new CartOption(carts, goods, storeCosts, goods.add(storeCosts), null));
    }

    private static BigDecimal storeCost(PurchaseStore store, BigDecimal goods, BigDecimal visitPenalty) {
        if (!store.online()) {
            return visitPenalty;
        }
        if (store.feesExcluded() || store.deliveryFee() == null) {
            return BigDecimal.ZERO;
        }
        boolean free = store.freeDeliveryFrom() != null && goods.compareTo(store.freeDeliveryFrom()) >= 0;
        return free ? BigDecimal.ZERO : store.deliveryFee();
    }

    /**
     * The cheapest options, always with the best single-store one when it exists. A set of several stores is
     * offered only when it is cheaper than buying everything in one store.
     */
    private static List<CartOption> best(List<CartOption> candidates) {
        Optional<CartOption> bestSingle = candidates.stream().filter(CartOption::singleStore).min(CHEAPEST);
        List<CartOption> sorted = candidates.stream()
                .filter(o -> o.singleStore() || bestSingle.isEmpty() || o.total().compareTo(bestSingle.get().total()) < 0)
                .sorted(CHEAPEST)
                .toList();
        List<CartOption> chosen = new ArrayList<>(sorted.subList(0, Math.min(MAX_OPTIONS, sorted.size())));
        if (bestSingle.isPresent() && !chosen.contains(bestSingle.get())) {
            chosen.set(chosen.size() - 1, bestSingle.get());
        }
        return chosen.stream()
                .map(o -> new CartOption(o.stores(), o.goods(), o.storeCosts(), o.total(),
                        bestSingle.map(single -> single.total().subtract(o.total())).orElse(null)))
                .toList();
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }
}
