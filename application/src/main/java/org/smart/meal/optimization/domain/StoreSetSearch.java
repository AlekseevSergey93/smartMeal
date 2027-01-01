package org.smart.meal.optimization.domain;

import org.smart.meal.pricing.PurchaseStore;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.smart.meal.optimization.domain.CartOptimizer.cents;

/**
 * For a fixed set of stores any feasible allocation can include every item sold there:
 * adding a line cannot violate a minimum order. Rank sets by this coverage before looking at price.
 * A first pass finds cheap feasible allocations. A second pass solves only sets where moving
 * items can still improve the result. Buffers are reused across sets.
 */
final class StoreSetSearch {
    private final List<StoreCart> stores;
    private final BigDecimal visitPenalty;
    private final CartOptimizer.Candidates candidates;
    private final long deadline;
    private final BitSet[] available;
    private final BitSet[] covered;
    private final long[][] prices;
    private final long[][] prefixPrices;
    private final long[][] suffixPrices;
    private final long[] minimum;
    private final long[] fixed;
    private final long[] delivery;
    private final long[] freeFrom;
    private final int[] chosen;
    private final long[] subtotal;
    private final int[] owner;
    private final Map<UUID, Integer> index = new HashMap<>();
    private final int[] assigned;
    private final Pending[] pending;
    private int visited;

    private record Pending(int count, long bound, int[] stores) {}

    StoreSetSearch(List<StoreCart> stores, int limit, BigDecimal visitPenalty, long deadline) {
        this.stores = stores;
        this.visitPenalty = visitPenalty;
        candidates = new CartOptimizer.Candidates(stores, limit);
        this.deadline = deadline;
        for (StoreCart cart : stores) {
            for (CartLine line : cart.lines()) {
                index.computeIfAbsent(line.item().itemId(), id -> index.size());
            }
        }
        int n = stores.size();
        available = new BitSet[n];
        prices = new long[n][index.size()];
        minimum = new long[n];
        fixed = new long[n];
        delivery = new long[n];
        freeFrom = new long[n];
        for (int s = 0; s < n; s++) {
            StoreCart cart = stores.get(s);
            PurchaseStore store = cart.store();
            available[s] = new BitSet(index.size());
            Arrays.fill(prices[s], Long.MAX_VALUE);
            for (CartLine line : cart.lines()) {
                int i = index.get(line.item().itemId());
                available[s].set(i);
                prices[s][i] = cents(line.cost());
            }
            minimum[s] = store.online() && store.minOrder() != null ? cents(store.minOrder()) : 0;
            // The fee on the largest possible order is unavoidable for this store.
            fixed[s] = cents(cart.storeCost());
            delivery[s] = cents(StoreCart.fixedCost(store, visitPenalty)) - fixed[s];
            freeFrom[s] = delivery[s] == 0 ? 0 : cents(store.freeDeliveryFrom());
        }
        limit = Math.min(limit, Math.min(n, index.size()));
        chosen = new int[limit];
        assigned = new int[limit];
        pending = new Pending[limit + 1];
        prefixPrices = new long[limit][index.size()];
        Arrays.fill(prefixPrices[0], Long.MAX_VALUE);
        suffixPrices = new long[n][index.size()];
        for (int s = n - 1; s >= 0; s--) {
            for (int i = 0; i < index.size(); i++) {
                suffixPrices[s][i] = s == n - 1 ? prices[s][i] : Math.min(prices[s][i], suffixPrices[s + 1][i]);
            }
        }
        subtotal = new long[limit];
        owner = new int[index.size()];
        covered = new BitSet[limit + 1];
        Arrays.setAll(covered, i -> new BitSet(index.size()));
    }

    Set<UUID> singleStoreItems() {
        return candidates.singleStoreItems();
    }

    List<CartOption> options() {
        return candidates.options(singleStoreItems());
    }

    boolean scan() {
        return chosen.length >= 2 && visit(0, 0, false);
    }

    boolean refine() {
        // Try the most promising set for each size first. Alphabetical enumeration alone
        // can spend the whole budget on smaller baskets before reaching a full one.
        boolean remaining = false;
        for (int size = chosen.length; size >= 2; size--) {
            Pending first = pending[size];
            if (first != null && candidates.competitive(size, first.count(), first.bound())) {
                if (solve(first.stores(), size)) {
                    return true;
                }
                remaining |= candidates.competitive(size, first.count(), first.bound());
            }
        }
        return remaining && visit(0, 0, true);
    }

    private boolean visit(int depth, int from, boolean refine) {
        BitSet union = covered[depth + 1];
        long[] prefix = prefixPrices[depth];
        // Once all items can be covered, even buying at the cheapest prices across the
        // whole remaining suffix must be competitive. Otherwise prune this branch.
        if (depth > 0 && candidates.covers(depth + 1, index.size())
                && !canBeatCutoff(depth + 1, prefix, suffixPrices[from], false)) {
            return false;
        }
        for (int s = from; s < stores.size(); s++) {
            if ((visited++ & 255) == 0 && deadline - System.nanoTime() <= 0) {
                return true;
            }
            chosen[depth] = s;
            union.clear();
            union.or(covered[depth]);
            union.or(available[s]);
            int size = depth + 1;
            int count = union.cardinality();
            if (size >= 2 && size <= count && candidates.competitive(size, count, 0)
                    && (count < index.size() || canBeatCutoff(size, prefix, prices[s], true))
                    && evaluate(size, union, count, refine)) {
                return true;
            }
            if (size < chosen.length && s + 1 < stores.size()) {
                long[] next = prefixPrices[size];
                for (int i = 0; i < next.length; i++) {
                    next[i] = Math.min(prefix[i], prices[s][i]);
                }
                if (visit(size, s + 1, refine)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean canBeatCutoff(int size, long[] prefix, long[] additional, boolean allAvailable) {
        long lowerBound = 0;
        for (int i = 0; i < prefix.length; i++) {
            long price = Math.min(prefix[i], additional[i]);
            if (!allAvailable && price == Long.MAX_VALUE) {
                return false;
            }
            lowerBound += price;
        }
        return candidates.competitive(size, prefix.length, lowerBound);
    }

    private boolean evaluate(int size, BitSet union, int count, boolean refine) {
        Arrays.fill(subtotal, 0);
        Arrays.fill(assigned, 0);
        for (int i = union.nextSetBit(0); i >= 0; i = union.nextSetBit(i + 1)) {
            int best = 0;
            long price = prices[chosen[0]][i];
            for (int k = 1; k < size; k++) {
                long other = prices[chosen[k]][i];
                if (other < price) {
                    price = other;
                    best = k;
                }
            }
            owner[i] = best;
            subtotal[best] += price;
            assigned[best]++;
        }

        boolean valid = true;
        boolean needsMove = false;
        long goods = 0;
        long minGoods = 0;
        long fees = 0;
        for (int k = 0; k < size; k++) {
            int s = chosen[k];
            valid &= assigned[k] > 0 && subtotal[k] >= minimum[s];
            needsMove |= assigned[k] > 0 && (subtotal[k] < minimum[s] || subtotal[k] < freeFrom[s]);
            goods += subtotal[k];
            minGoods += minimum[s];
            fees += fixed[s];
        }
        long lowerBound = Math.max(goods, minGoods) + fees;
        // An empty store cannot improve on the subset of used stores when that
        // subset meets every minimum and already pays only unavoidable fees.
        if (!valid && !needsMove || !candidates.competitive(size, count, lowerBound)) {
            return false;
        }
        // A cheap feasible split matters even when CP-SAT cannot finish. Keep the
        // original lower bound: moving a line greedily is not a proof of optimality.
        if (!refine && (valid || repair(size, union))) {
            long cost = fees;
            for (int k = 0; k < size; k++) {
                int s = chosen[k];
                cost += subtotal[k] + (subtotal[k] < freeFrom[s] ? delivery[s] : 0);
            }
            if (candidates.competitive(size, count, cost)) {
                accept(size);
            }
            if (cost == lowerBound) {
                return false;
            }
        }
        if (!needsMove) {
            return false;
        }
        Pending first = pending[size];
        if (!refine) {
            if (first == null || count > first.count() || count == first.count() && lowerBound < first.bound()) {
                pending[size] = new Pending(count, lowerBound, Arrays.copyOf(chosen, size));
            }
            return false;
        }
        return first != null && !Arrays.equals(chosen, 0, size, first.stores(), 0, size) && solve(chosen, size);
    }

    /** Fill short orders with shared items without making another order infeasible. */
    private boolean repair(int size, BitSet union) {
        for (int k = 0; k < size; k++) {
            int target = chosen[k];
            while (assigned[k] == 0 || subtotal[k] < minimum[target]) {
                long extra = Long.MAX_VALUE;
                int move = -1;
                for (int i = union.nextSetBit(0); i >= 0; i = union.nextSetBit(i + 1)) {
                    int from = owner[i];
                    int source = chosen[from];
                    if (from == k || assigned[from] <= 1 || prices[target][i] == Long.MAX_VALUE
                            || subtotal[from] - prices[source][i] < minimum[source]) {
                        continue;
                    }
                    long delta = prices[target][i] - prices[source][i];
                    if (delta < extra) {
                        move = i;
                        extra = delta;
                    }
                }
                if (move < 0) {
                    return false;
                }
                int from = owner[move];
                assigned[from]--;
                subtotal[from] -= prices[chosen[from]][move];
                owner[move] = k;
                assigned[k]++;
                subtotal[k] += prices[target][move];
            }
        }
        return true;
    }

    private void accept(int size) {
        List<StoreCart> carts = new ArrayList<>();
        for (int k = 0; k < size; k++) {
            StoreCart store = stores.get(chosen[k]);
            List<CartLine> lines = new ArrayList<>();
            for (CartLine line : store.lines()) {
                if (owner[index.get(line.item().itemId())] == k) {
                    lines.add(line);
                }
            }
            carts.add(StoreCart.of(store.store(), lines, visitPenalty));
        }
        candidates.add(CartOption.of(carts));
    }

    private boolean solve(int[] indices, int size) {
        if (deadline - System.nanoTime() <= 0) {
            return true;
        }
        List<StoreCart> subset = new ArrayList<>();
        for (int k = 0; k < size; k++) {
            subset.add(stores.get(indices[k]));
        }
        return new CpSatCartSearch(subset, visitPenalty).solve(deadline, candidates::add);
    }
}
