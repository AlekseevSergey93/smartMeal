package org.smart.meal.optimization.domain;

import org.junit.jupiter.api.Test;
import org.smart.meal.pricing.PurchaseStore;
import org.smart.meal.pricing.StoreOffer;
import org.smart.meal.pricing.StoreOffers;
import org.smart.meal.shopping.PurchaseItem;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** Independent reference: assign each item to a store or skip it, including all partial baskets. */
class CartOptimizerExhaustiveTest {
    private static final int ITEMS = 5;
    private static final int STORES = 4;
    private static final int VISIT = 250;

    private record Result(String stores, int covered, int cents) {}
    private static final Comparator<Result> ORDER = Comparator.comparingInt(Result::covered).reversed()
            .thenComparingInt(Result::cents).thenComparingInt(r -> r.stores().length()).thenComparing(Result::stores);

    @Test
    void matchesExhaustiveAssignmentsAcrossDifferentPricesAndMinimumOrders() {
        Random random = new Random(42);
        for (int trial = 0; trial < 40; trial++) {
            List<PurchaseStore> stores = new ArrayList<>();
            for (int s = 0; s < STORES; s++) {
                String code = Integer.toString(s);
                stores.add(new PurchaseStore(UUID.randomUUID(), code, code, s != 0,
                        eur(350), eur(1400), eur(random.nextInt(1200)), s == 3));
            }
            List<PurchaseItem> items = new ArrayList<>();
            List<StoreOffer> offers = new ArrayList<>();
            int[][] prices = new int[ITEMS][STORES];
            for (int i = 0; i < ITEMS; i++) {
                UUID id = UUID.randomUUID();
                items.add(new PurchaseItem(id, id, "item", BigDecimal.ONE));
                for (int s = 0; s < STORES; s++) {
                    if (s == i % STORES || random.nextBoolean()) {
                        prices[i][s] = 100 + random.nextInt(900);
                        offers.add(new StoreOffer(UUID.randomUUID(), stores.get(s).id(), id, "product",
                                BigDecimal.ONE, eur(prices[i][s]), null));
                    }
                }
            }

            Map<String, Result> reference = new HashMap<>();
            assign(prices, stores, 0, 0, new int[STORES], reference);
            for (int limit = 1; limit <= STORES; limit++) {
                CartPlan actual = CartOptimizer.optimize(items, new StoreOffers(stores, offers), limit, eur(VISIT));
                assertThat(actual.searchLimited()).isFalse();
                assertThat(actual.options().stream().map(option -> new Result(
                        option.stores().stream().map(c -> c.store().code()).collect(Collectors.joining()),
                        option.stores().stream().mapToInt(c -> c.lines().size()).sum(),
                        option.total().movePointRight(2).intValueExact())).toList())
                        .as("trial %d, limit %d", trial, limit).isEqualTo(expected(reference, limit));
            }
        }
    }

    private static void assign(int[][] prices, List<PurchaseStore> stores, int item, int covered,
                               int[] goods, Map<String, Result> reference) {
        if (item < ITEMS) {
            assign(prices, stores, item + 1, covered, goods, reference);
            for (int s = 0; s < STORES; s++) {
                if (prices[item][s] != 0) {
                    goods[s] += prices[item][s];
                    assign(prices, stores, item + 1, covered + 1, goods, reference);
                    goods[s] -= prices[item][s];
                }
            }
            return;
        }
        if (covered == 0) {
            return;
        }
        StringBuilder codes = new StringBuilder();
        int total = 0;
        for (int s = 0; s < STORES; s++) {
            if (goods[s] == 0) {
                continue;
            }
            PurchaseStore store = stores.get(s);
            if (store.online() && eur(goods[s]).compareTo(store.minOrder()) < 0) {
                return;
            }
            codes.append(store.code());
            total += goods[s];
            if (!store.online()) {
                total += VISIT;
            } else if (!store.feesExcluded() && goods[s] < 1400) {
                total += 350;
            }
        }
        Result result = new Result(codes.toString(), covered, total);
        reference.merge(result.stores(), result, (a, b) -> ORDER.compare(a, b) < 0 ? a : b);
    }

    private static List<Result> expected(Map<String, Result> reference, int limit) {
        List<Result> ranked = reference.values().stream().filter(r -> r.stores().length() <= limit)
                .sorted(ORDER).toList();
        if (ranked.isEmpty() || ranked.getFirst().covered() < ITEMS) {
            return ranked.stream().limit(1).toList();
        }
        List<Result> full = ranked.stream().filter(r -> r.covered() == ITEMS).toList();
        List<Result> singles = full.stream().filter(r -> r.stores().length() == 1).toList();
        if (singles.isEmpty()) {
            return full.stream().limit(3).toList();
        }
        List<Result> selected = new ArrayList<>(full.stream()
                .filter(r -> r.cents() < singles.getFirst().cents()).limit(2).toList());
        selected.addAll(singles);
        return selected.stream().limit(3).toList();
    }

    private static BigDecimal eur(int cents) {
        return BigDecimal.valueOf(cents, 2);
    }
}
