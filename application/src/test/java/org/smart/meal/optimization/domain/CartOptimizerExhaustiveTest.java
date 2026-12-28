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

    private record Result(String stores, int mask, int cents) {
        int covered() {
            return Integer.bitCount(mask);
        }
    }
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
                List<Result> expected = expected(reference, limit);
                assertThat(results(actual.options(), items))
                        .as("trial %d, limit %d", trial, limit).isEqualTo(expected);
                if (expected.isEmpty()) {
                    assertThat(actual.comparison()).isEmpty();
                    continue;
                }
                Result single = expected.getLast();
                for (int i = 0; i < expected.size(); i++) {
                    Result option = expected.get(i);
                    BigDecimal savings = actual.options().get(i).savings();
                    if (single.mask() == option.mask()) {
                        assertThat(savings).isEqualByComparingTo(eur(single.cents() - option.cents()));
                    } else {
                        assertThat(savings).isNull();
                    }
                }
                if (expected.stream().anyMatch(r -> r.mask() != single.mask())) {
                    int[][] subset = new int[ITEMS][STORES];
                    for (int i = 0; i < ITEMS; i++) {
                        if ((single.mask() & (1 << i)) != 0) {
                            subset[i] = prices[i];
                        }
                    }
                    Map<String, Result> fixed = new HashMap<>();
                    assign(subset, stores, 0, 0, new int[STORES], fixed);
                    assertThat(results(actual.comparison(), items)).isEqualTo(expected(fixed, limit));
                } else {
                    assertThat(actual.comparison()).isEmpty();
                }
            }
        }
    }

    private static List<Result> results(List<CartOption> options, List<PurchaseItem> items) {
        return options.stream().map(option -> new Result(
                option.stores().stream().map(c -> c.store().code()).collect(Collectors.joining()),
                option.stores().stream().flatMap(c -> c.lines().stream())
                        .mapToInt(line -> 1 << items.indexOf(line.item())).sum(),
                option.total().movePointRight(2).intValueExact())).toList();
    }

    private static void assign(int[][] prices, List<PurchaseStore> stores, int item, int mask,
                               int[] goods, Map<String, Result> reference) {
        if (item < ITEMS) {
            assign(prices, stores, item + 1, mask, goods, reference);
            for (int s = 0; s < STORES; s++) {
                if (prices[item][s] != 0) {
                    goods[s] += prices[item][s];
                    assign(prices, stores, item + 1, mask | (1 << item), goods, reference);
                    goods[s] -= prices[item][s];
                }
            }
            return;
        }
        if (mask == 0) {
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
        Result result = new Result(codes.toString(), mask, total);
        reference.merge(result.stores(), result, (a, b) -> ORDER.compare(a, b) < 0 ? a : b);
    }

    private static List<Result> expected(Map<String, Result> reference, int limit) {
        List<Result> winners = new ArrayList<>();
        for (int k = limit; k >= 1; k--) {
            int maxStores = k;
            reference.values().stream().filter(r -> r.stores().length() <= maxStores)
                    .min(ORDER).filter(r -> !winners.contains(r)).ifPresent(winners::add);
        }
        return winners;
    }

    private static BigDecimal eur(int cents) {
        return BigDecimal.valueOf(cents, 2);
    }
}
