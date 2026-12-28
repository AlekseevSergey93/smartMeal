package org.smart.meal.optimization.domain;

import com.google.ortools.Loader;
import org.junit.jupiter.api.Test;
import org.smart.meal.pricing.PurchaseStore;
import org.smart.meal.pricing.StoreOffer;
import org.smart.meal.pricing.StoreOffers;
import org.smart.meal.shopping.PurchaseItem;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

class CartOptimizerTest {

    private static final BigDecimal PENALTY = new BigDecimal("3.00");

    private final UUID chicken = UUID.randomUUID();
    private final UUID rice = UUID.randomUUID();
    private final UUID spice = UUID.randomUUID();

    private final PurchaseStore a = offline("A");
    private final PurchaseStore b = offline("B");

    @Test
    void movesAnItemToReachTheMinimumOrder() {
        PurchaseStore shop = online("A", "0", null, "10.00");
        List<PurchaseItem> items = List.of(item(chicken, "1000"), item(rice, "500"), item(spice, "20"));
        StoreOffers offers = new StoreOffers(List.of(shop, b), List.of(
                offer(shop, chicken, "1000", "6"), offer(shop, rice, "500", "4"),
                offer(b, rice, "500", "3"), offer(b, spice, "20", "7")));

        CartPlan plan = CartOptimizer.optimize(items, offers, 5, BigDecimal.ZERO);

        assertThat(plan.searchLimited()).isFalse();
        assertThat(plan.missing()).isEmpty();
        assertThat(plan.options()).hasSize(2).first().satisfies(option -> {
            assertThat(option.total()).isEqualByComparingTo("17.00");
            assertThat(option.savings()).isNull();
            assertThat(option.stores().getFirst().goods()).isEqualByComparingTo("10.00");
        });
    }

    @Test
    void firstPassAlreadyCoversTheListWhenCheapSharedItemsCanFillShortOrders() {
        PurchaseStore small = online("A", "0", null, "10.00");
        PurchaseStore produce = online("C", "0", null, "12.00");
        UUID milk = UUID.randomUUID();
        UUID mint = UUID.randomUUID();
        PurchaseItem meat = item(chicken, "100");
        PurchaseItem grain = item(rice, "100");
        PurchaseItem drink = item(milk, "100");
        PurchaseItem herb = item(mint, "100");
        // Buying rice and milk from B leaves both other orders short.
        var stores = List.of(
                cart(small, line(small, meat, "6"), line(small, grain, "4")),
                cart(b, line(b, grain, "3"), line(b, drink, "2"), line(b, item(spice, "100"), "1")),
                cart(produce, line(produce, herb, "9"), line(produce, drink, "3")));
        var search = new StoreSetSearch(stores, 3, BigDecimal.ZERO, Long.MAX_VALUE);
        assertThat(search.scan()).isFalse();
        // Inspect the result before any CP-SAT call.
        assertThat(search.options()).extracting(o -> o.stores().size()).containsExactly(3, 2, 1);
        assertThat(search.options().getFirst().stores()).extracting(s -> s.goods().toPlainString())
                .containsExactly("10.00", "1.00", "12.00");
    }

    private static StoreCart cart(PurchaseStore store, CartLine... lines) {
        return StoreCart.of(store, List.of(lines), BigDecimal.ZERO);
    }

    private static CartLine line(PurchaseStore store, PurchaseItem item, String price) {
        return PackSelector.line(item, offer(store, item.ingredientId(), "100", price)).orElseThrow();
    }

    @Test
    void reallocatesForFreeDeliveryWithoutListingTheSameStoresTwice() {
        PurchaseStore shop = online("A", "4.00", "10.00", null);
        List<PurchaseItem> items = List.of(item(chicken, "1000"), item(rice, "500"), item(spice, "20"));
        StoreOffers offers = new StoreOffers(List.of(shop, b), List.of(
                offer(shop, chicken, "1000", "6"), offer(shop, rice, "500", "4"),
                offer(b, rice, "500", "3"), offer(b, spice, "20", "7")));

        CartPlan plan = CartOptimizer.optimize(items, offers, 2, BigDecimal.ZERO);

        assertThat(plan.options()).hasSize(2).first().satisfies(option -> {
            assertThat(option.total()).isEqualByComparingTo("17");
            assertThat(option.storeCosts()).isEqualByComparingTo("0");
        });
    }

    @Test
    void comparesTheSameHundredItemsWithTheCheapestSingleStore() {
        PurchaseStore metro = offline("METRO");
        PurchaseStore sklavenitis = offline("SKLAVENITIS");
        PurchaseStore fresh = offline("FRESH");
        List<PurchaseItem> items = new ArrayList<>();
        List<StoreOffer> offers = new ArrayList<>();
        for (int i = 0; i < 97; i++) {
            UUID id = UUID.randomUUID();
            items.add(item(id, "100"));
            offers.add(offer(metro, id, "100", "1"));
            offers.add(offer(sklavenitis, id, "100", "1"));
        }
        items.addAll(List.of(item(chicken, "100"), item(rice, "100"), item(spice, "100")));
        offers.addAll(List.of(
                offer(metro, chicken, "100", "10"), offer(metro, rice, "100", "30"), offer(metro, spice, "100", "63"),
                offer(sklavenitis, chicken, "100", "25"), offer(sklavenitis, rice, "100", "20"),
                offer(sklavenitis, spice, "100", "63"), offer(fresh, spice, "100", "53")));
        StoreOffers input = new StoreOffers(List.of(metro, sklavenitis, fresh), offers);
        CartPlan singles = CartOptimizer.optimize(items, input, 1, BigDecimal.ZERO);
        assertThat(singles.options()).extracting(o -> o.total().toPlainString()).containsExactly("200.00");

        CartPlan plan = CartOptimizer.optimize(items, input, 5, BigDecimal.ZERO);
        assertThat(plan.missing()).isEmpty();
        assertThat(plan.options()).extracting(o -> o.total().toPlainString(), o -> o.savings().toPlainString())
                .containsExactly(tuple("180.00", "20.00"), tuple("190.00", "10.00"), tuple("200.00", "0.00"));
        assertThat(stores(plan.options().getFirst())).containsExactly("FRESH", "METRO", "SKLAVENITIS");
        assertThat(stores(plan.options().getLast())).containsExactly("METRO");

        CartPlan limited = CartOptimizer.optimize(items, input, 5, BigDecimal.ZERO, Duration.ZERO);
        assertThat(limited.searchLimited()).isTrue();
        assertThat(limited.options()).isEqualTo(singles.options());
    }

    @Test
    void fiveStoreLimitDoesNotHideTheSixthStoresMissingItem() {
        List<PurchaseStore> stores = IntStream.range(0, 6).mapToObj(i -> offline("S" + i)).toList();
        List<PurchaseItem> items = new ArrayList<>();
        List<StoreOffer> offers = new ArrayList<>();
        for (int i = 0; i < stores.size(); i++) {
            UUID id = UUID.randomUUID();
            items.add(item(id, "100"));
            offers.add(offer(stores.get(i), id, "100", String.valueOf(i + 1)));
        }

        CartPlan plan = CartOptimizer.optimize(items, new StoreOffers(stores, offers), 5, BigDecimal.ZERO);
        assertThat(plan.options()).extracting(o -> o.stores().size()).containsExactly(5, 4, 3, 2, 1);
        assertThat(plan.options()).first().satisfies(option -> {
            assertThat(option.stores()).hasSize(5);
            assertThat(option.total()).isEqualByComparingTo("15");
            assertThat(option.savings()).isNull();
        });
        assertThat(plan.missing()).containsExactly(items.getLast());
    }

    @Test
    void cheapSpiceDoesNotMakeASeparateOrder() {
        List<PurchaseItem> items = List.of(item(chicken, "1000"), item(rice, "500"), item(spice, "20"));
        StoreOffers offers = new StoreOffers(List.of(a, b), List.of(
                offer(a, chicken, "1000", "8.00"), offer(a, rice, "500", "1.50"), offer(a, spice, "50", "0.90"),
                offer(b, spice, "50", "0.50")));

        CartPlan plan = CartOptimizer.optimize(items, offers, 2, PENALTY);

        // A + B saves €0.40 on the spice but costs one more visit (€3): not offered at all
        assertThat(plan.options()).hasSize(1);
        CartOption best = plan.options().get(0);
        assertThat(stores(best)).containsExactly("A");
        assertThat(best.goods()).isEqualByComparingTo("10.40");
        assertThat(best.storeCosts()).isEqualByComparingTo("3.00");
        assertThat(best.total()).isEqualByComparingTo("13.40");
        assertThat(best.savings()).isEqualByComparingTo("0");
        assertThat(plan.missing()).isEmpty();
    }

    @Test
    void secondStoreIsUsedWhenTheSavingsExceedItsCost() {
        List<PurchaseItem> items = List.of(item(chicken, "2000"), item(rice, "500"));
        StoreOffers offers = new StoreOffers(List.of(a, b), List.of(
                offer(a, chicken, "1000", "9.00"), offer(a, rice, "500", "1.50"),
                offer(b, chicken, "1000", "6.00"), offer(b, rice, "500", "2.00")));

        CartPlan plan = CartOptimizer.optimize(items, offers, 2, PENALTY);

        // A+B: 12.00 + 1.50 + 6 = 19.50 is dearer than B: 14.00 + 3 = 17.00; A: 19.50 + 3 = 22.50
        assertThat(plan.options()).extracting(o -> stores(o).toString(), o -> o.total().toPlainString())
                .containsExactly(tuple("[B]", "17.00"));

        // cheaper by two stores: chicken in B, rice in A
        StoreOffers twoStores = new StoreOffers(List.of(a, b), List.of(
                offer(a, chicken, "1000", "12.00"), offer(a, rice, "500", "6.00"),
                offer(b, chicken, "1000", "6.00"), offer(b, rice, "500", "9.00")));
        plan = CartOptimizer.optimize(items, twoStores, 2, PENALTY);

        // A+B: 12.00 + 6.00 + 6 = 24.00 is not cheaper than B alone: 12.00 + 9.00 + 3 = 24.00
        assertThat(plan.options()).extracting(o -> stores(o).toString()).containsExactly("[B]");

        StoreOffers bigSavings = new StoreOffers(List.of(a, b), List.of(
                offer(a, chicken, "1000", "12.00"), offer(a, rice, "500", "2.00"),
                offer(b, chicken, "1000", "6.00"), offer(b, rice, "500", "9.00")));
        plan = CartOptimizer.optimize(items, bigSavings, 2, PENALTY);

        // A+B: 12.00 + 2.00 + 6 = 20.00; B: 21.00 + 3 = 24.00; A: 26.00 + 3 = 29.00
        CartOption best = plan.options().get(0);
        assertThat(stores(best)).containsExactly("A", "B");
        assertThat(best.total()).isEqualByComparingTo("20.00");
        assertThat(best.savings()).isEqualByComparingTo("4.00");
        assertThat(best.stores().get(0).lines()).extracting(l -> l.item().ingredientId()).containsExactly(rice);
        assertThat(best.stores().get(1).lines()).extracting(l -> l.item().ingredientId()).containsExactly(chicken);
        assertThat(plan.options()).extracting(o -> stores(o).toString()).containsExactly("[A, B]", "[B]");
        assertThat(plan.options().getLast().savings()).isEqualByComparingTo("0");
    }

    @Test
    void maxStoresLimitsTheSets() {
        List<PurchaseItem> items = List.of(item(chicken, "1000"), item(rice, "500"));
        StoreOffers offers = new StoreOffers(List.of(a, b), List.of(
                offer(a, chicken, "1000", "20.00"), offer(a, rice, "500", "1.00"),
                offer(b, chicken, "1000", "5.00"), offer(b, rice, "500", "10.00")));

        CartPlan plan = CartOptimizer.optimize(items, offers, 1, PENALTY);

        assertThat(plan.options()).allMatch(CartOption::singleStore);
        assertThat(plan.options()).extracting(o -> stores(o).toString()).containsExactly("[B]");
        assertThatThrownBy(() -> CartOptimizer.optimize(items, offers, 0, PENALTY))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CartOptimizer.optimize(items, offers, 6, PENALTY))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void keepsOneWinnerPerLimitBreakingTiesByCode() {
        PurchaseStore c = offline("C");
        UUID oil = UUID.randomUUID();
        List<PurchaseItem> items = List.of(item(chicken, "1000"), item(rice, "1000"), item(oil, "1000"));
        // every store is cheap for one product and dear for the others
        StoreOffers offers = new StoreOffers(List.of(a, b, c), List.of(
                offer(a, chicken, "1000", "5.00"), offer(a, rice, "1000", "20.00"), offer(a, oil, "1000", "20.00"),
                offer(b, chicken, "1000", "20.00"), offer(b, rice, "1000", "5.00"), offer(b, oil, "1000", "20.00"),
                offer(c, chicken, "1000", "20.00"), offer(c, rice, "1000", "20.00"), offer(c, oil, "1000", "5.00")));

        CartPlan plan = CartOptimizer.optimize(items, offers, 3, PENALTY);

        // A+B+C: 15 + 9 = 24; pairs: 30 + 6 = 36 (three of them); single stores: 45 + 3 = 48 (A first by code).
        assertThat(plan.options()).extracting(o -> stores(o).toString(), o -> o.total().toPlainString())
                .containsExactly(
                        tuple("[A, B, C]", "24.00"),
                        tuple("[A, B]", "36.00"),
                        tuple("[A]", "48.00"));
        assertThat(plan.options()).extracting(o -> o.savings().toPlainString())
                .containsExactly("24.00", "12.00", "0.00");
    }

    @Test
    void onlineStorePaysDeliveryBelowTheFreeThreshold() {
        PurchaseStore online = online("WEB", "4.00", "30.00", null);
        List<PurchaseItem> items = List.of(item(chicken, "1000"));

        CartOption belowThreshold = CartOptimizer.optimize(items, new StoreOffers(List.of(online),
                List.of(offer(online, chicken, "1000", "10.00"))), 2, PENALTY).options().get(0);
        assertThat(belowThreshold.storeCosts()).isEqualByComparingTo("4.00");
        assertThat(belowThreshold.total()).isEqualByComparingTo("14.00");
        assertThat(belowThreshold.stores().get(0).store().online()).isTrue();

        CartOption free = CartOptimizer.optimize(List.of(item(chicken, "3000")), new StoreOffers(List.of(online),
                List.of(offer(online, chicken, "1000", "10.00"))), 2, PENALTY).options().get(0);
        assertThat(free.storeCosts()).isEqualByComparingTo("0");
        assertThat(free.total()).isEqualByComparingTo("30.00");

        PurchaseStore freeDelivery = online("FREE", null, null, null);
        CartOption noFee = CartOptimizer.optimize(items, new StoreOffers(List.of(freeDelivery),
                List.of(offer(freeDelivery, chicken, "1000", "10.00"))), 2, PENALTY).options().get(0);
        assertThat(noFee.storeCosts()).isEqualByComparingTo("0");
    }

    @Test
    void orderBelowTheMinimumIsNotAllowed() {
        PurchaseStore online = online("WEB", "0", null, "25.00");
        List<PurchaseItem> items = List.of(item(chicken, "1000"), item(rice, "500"));
        StoreOffers offers = new StoreOffers(List.of(a, online), List.of(
                offer(a, chicken, "1000", "12.00"), offer(a, rice, "500", "2.00"),
                offer(online, chicken, "1000", "8.00"), offer(online, rice, "500", "1.00")));

        CartPlan plan = CartOptimizer.optimize(items, offers, 2, PENALTY);

        // the online order (9.00) is below its minimum of 25.00: only the offline store remains
        assertThat(plan.options()).extracting(o -> stores(o).toString()).containsExactly("[A]");

        CartPlan nothing = CartOptimizer.optimize(items,
                new StoreOffers(List.of(online), offers.offers().subList(2, 4)), 2, PENALTY);
        assertThat(nothing.options()).isEmpty();
        assertThat(nothing.missing()).containsExactlyElementsOf(items);
        assertThat(nothing.availability().values()).allSatisfy(a -> {
            assertThat(a.reason()).isEqualTo(CartPlan.Availability.Reason.MINIMUM_ORDER);
            assertThat(a.stores()).containsExactly("WEB");
        });
    }

    @Test
    void fullCartWinsOverCheaperPartialCarts() {
        List<PurchaseItem> items = List.of(item(chicken, "1000"), item(rice, "500"));
        StoreOffers offers = new StoreOffers(List.of(a, b), List.of(
                offer(a, chicken, "1000", "8.00"), offer(b, rice, "500", "1.00")));

        CartPlan plan = CartOptimizer.optimize(items, offers, 2, PENALTY);

        assertThat(plan.options()).extracting(o -> stores(o).toString()).containsExactly("[A, B]", "[B]");
        assertThat(plan.options().get(0).savings()).as("no single store sells everything").isNull();
        CartPlan partial = CartOptimizer.optimize(items, offers, 1, PENALTY);
        assertThat(partial.options()).singleElement().satisfies(option -> {
            assertThat(stores(option)).containsExactly("B");
            assertThat(option.savings()).isEqualByComparingTo("0");
        });
        assertThat(partial.missing()).containsExactly(items.getFirst());
    }

    @Test
    void partialCartMaximizesCoverageBeforePriceAndRespectsMinimumOrders() {
        PurchaseStore c = online("C", "0", null, "25.00");
        List<PurchaseItem> items = List.of(item(chicken, "1000"), item(rice, "500"), item(spice, "10"));
        StoreOffers offers = new StoreOffers(List.of(a, b, c), List.of(
                offer(a, chicken, "1000", "8.00"), offer(a, rice, "500", "2.00"),
                offer(b, spice, "50", "1.00"), offer(c, spice, "50", "0.50"),
                offer(c, chicken, "1000", "2.00"), offer(c, rice, "500", "1.00")));

        CartPlan plan = CartOptimizer.optimize(items, offers, 1, PENALTY);

        assertThat(plan.options()).singleElement().satisfies(option -> {
            assertThat(stores(option)).containsExactly("A");
            assertThat(option.total()).isEqualByComparingTo("13");
            assertThat(option.savings()).isEqualByComparingTo("0");
        });
        assertThat(plan.missing()).containsExactly(items.getLast());
    }

    @Test
    void positionsSoldNowhereAreMissing() {
        PurchaseItem unmatched = new PurchaseItem(UUID.randomUUID(), null, "Ponzu sauce", new BigDecimal("30"));
        PurchaseItem notSold = item(spice, "10");
        List<PurchaseItem> items = List.of(item(chicken, "1000"), unmatched, notSold);
        StoreOffers offers = new StoreOffers(List.of(a), List.of(offer(a, chicken, "1000", "8.00")));

        CartPlan plan = CartOptimizer.optimize(items, offers, 2, PENALTY);

        assertThat(plan.missing()).containsExactly(unmatched, notSold);
        assertThat(plan.options()).hasSize(1);
        assertThat(plan.options().get(0).stores().get(0).lines()).hasSize(1);

        CartPlan empty = CartOptimizer.optimize(List.of(unmatched), offers, 2, PENALTY);
        assertThat(empty.options()).isEmpty();
        assertThat(empty.missing()).containsExactly(unmatched);
        assertThat(empty.availability().get(unmatched.itemId()).reason())
                .isEqualTo(CartPlan.Availability.Reason.UNMATCHED);

        StoreOffer loose = new StoreOffer(UUID.randomUUID(), a.id(), spice, "Loose spice", null, PENALTY, null);
        CartPlan unknown = CartOptimizer.optimize(List.of(notSold), new StoreOffers(List.of(a), List.of(loose)), 2, PENALTY);
        assertThat(unknown.availability().get(notSold.itemId()).reason())
                .isEqualTo(CartPlan.Availability.Reason.UNKNOWN_PACK);
    }

    @Test
    void repricesTheSameSubsetWithoutCountingMissingItemsAsSavings() {
        PurchaseStore c = offline("C");
        UUID unavailable = UUID.randomUUID();
        List<PurchaseItem> items = List.of(item(chicken, "100"), item(rice, "100"),
                item(spice, "10"), item(unavailable, "15"));
        StoreOffers offers = new StoreOffers(List.of(a, b, c), List.of(
                offer(a, chicken, "100", "8"), offer(a, rice, "100", "2"),
                offer(b, chicken, "100", "4"), offer(c, spice, "10", "1")));

        CartPlan plan = CartOptimizer.optimize(items, offers, 4, BigDecimal.ZERO);
        assertThat(plan.options()).extracting(o -> stores(o).toString(), o -> o.total().toPlainString())
                .containsExactly(tuple("[A, B, C]", "7.00"), tuple("[A, C]", "11.00"), tuple("[A]", "10.00"));
        assertThat(plan.options().getFirst().savings()).isNull();
        assertThat(plan.missing()).containsExactly(items.getLast());
        assertThat(plan.comparison()).extracting(o -> stores(o).toString(), o -> o.total().toPlainString(),
                        o -> o.savings().toPlainString())
                .containsExactly(tuple("[A, B]", "6.00", "4.00"), tuple("[A]", "10.00", "0.00"));
        assertThat(plan.comparison()).allSatisfy(o ->
                assertThat(o.missingFrom(items)).containsExactly(items.get(2), items.get(3)));
        assertThat(plan.availability().get(items.get(2).itemId()).stores()).containsExactly("C");
        assertThat(plan.availability().get(items.getLast().itemId()).reason())
                .isEqualTo(CartPlan.Availability.Reason.NO_OFFER);
    }

    @Test
    void comparisonRechecksMinimumOrdersAfterRemovingTheExtraItem() {
        PurchaseStore online = online("B", "0", null, "8");
        List<PurchaseItem> items = List.of(item(chicken, "100"), item(rice, "100"), item(spice, "10"));
        StoreOffers offers = new StoreOffers(List.of(a, online), List.of(
                offer(a, chicken, "100", "8"), offer(a, rice, "100", "2"),
                offer(online, chicken, "100", "4"), offer(online, spice, "10", "7")));

        CartPlan plan = CartOptimizer.optimize(items, offers, 2, BigDecimal.ZERO);

        assertThat(plan.options().getFirst().total()).isEqualByComparingTo("13");
        assertThat(plan.options().getFirst().savings()).isNull();
        assertThat(plan.comparison()).containsExactly(plan.options().getLast());
    }

    @Test
    void sameCountWithDifferentProductsCannotBeSubtracted() {
        PurchaseStore web = online("WEB", "0", null, "30");
        PurchaseStore left = online("LEFT", "0", null, "2");
        PurchaseStore right = online("RIGHT", "0", null, "2");
        UUID oil = UUID.randomUUID();
        List<PurchaseItem> items = List.of(item(chicken, "100"), item(rice, "100"),
                item(spice, "10"), item(oil, "100"));
        // WEB requires all three of its lines. The split also buys three, replacing spice with oil.
        StoreOffers offers = new StoreOffers(List.of(web, left, right), List.of(
                offer(web, chicken, "100", "10"), offer(web, rice, "100", "10"), offer(web, spice, "10", "10"),
                offer(left, chicken, "100", "1"), offer(left, oil, "100", "1"), offer(right, rice, "100", "2")));
        CartPlan plan = CartOptimizer.optimize(items, offers, 2, BigDecimal.ZERO);
        assertThat(stores(plan.options().getFirst())).containsExactly("LEFT", "RIGHT");
        assertThat(plan.options().getFirst().savings()).isNull();
        assertThat(plan.comparison()).containsExactly(plan.options().getLast());
    }

    @Test
    void packsCoverTheNeedAtTheLowestCost() {
        StoreOffer kilo = offer(a, rice, "1000", "2.50");
        StoreOffer half = offer(a, rice, "500", "1.00");
        StoreOffer unknownPack = new StoreOffer(UUID.randomUUID(), a.id(), rice, "rice loose", null,
                new BigDecimal("0.10"), null);

        // 300 g: one 500 g pack (1.00) is cheaper than one 1 kg pack (2.50); a pack without weight is not used
        CartLine small = PackSelector.cheapest(item(rice, "300"), List.of(kilo, half, unknownPack)).orElseThrow();
        assertThat(small.offer()).isEqualTo(half);
        assertThat(small.packs()).isEqualTo(1);

        // 1200 g: 3 × 500 g = 3.00 vs 2 × 1 kg = 5.00
        CartLine big = PackSelector.cheapest(item(rice, "1200"), List.of(kilo, half)).orElseThrow();
        assertThat(big.offer()).isEqualTo(half);
        assertThat(big.packs()).isEqualTo(3);
        assertThat(big.cost()).isEqualByComparingTo("3.00");

        // same cost: fewer leftovers (2 × 500 g instead of 1 × 2 kg)
        StoreOffer twoKilo = offer(a, rice, "2000", "2.00");
        CartLine sameCost = PackSelector.cheapest(item(rice, "900"), List.of(twoKilo, half)).orElseThrow();
        assertThat(sameCost.offer()).isEqualTo(half);
        assertThat(sameCost.packs()).isEqualTo(2);

        // unknown weight of the need: one pack of the cheapest product, the pack weight does not matter
        PurchaseItem toTaste = new PurchaseItem(UUID.randomUUID(), rice, "rice", null);
        CartLine one = PackSelector.cheapest(toTaste, List.of(kilo, unknownPack)).orElseThrow();
        assertThat(one.offer()).isEqualTo(unknownPack);
        assertThat(one.packs()).isEqualTo(1);

        assertThat(PackSelector.cheapest(item(rice, "300"), List.of(unknownPack))).isEmpty();
    }

    @Test
    void tenStoresWithFiveStoreLimitAreFast() {
        Loader.loadNativeLibraries(); // The application does this during service startup.
        List<PurchaseStore> stores = IntStream.range(0, 10).mapToObj(i -> offline("S" + i)).toList();
        List<PurchaseItem> items = new ArrayList<>();
        List<StoreOffer> offers = new ArrayList<>();
        for (int i = 0; i < 80; i++) {
            UUID ingredient = UUID.randomUUID();
            items.add(item(ingredient, String.valueOf(100 + i * 10)));
            for (int s = 0; s < stores.size(); s++) {
                for (String pack : List.of("250", "500", "1000")) {
                    offers.add(offer(stores.get(s), ingredient, pack,
                            String.valueOf(1 + (i * 7 + s * 13 + pack.length()) % 9) + ".49"));
                }
            }
        }

        long started = System.nanoTime();
        CartPlan plan = CartOptimizer.optimize(items, new StoreOffers(stores, offers), 5, PENALTY);
        long millis = (System.nanoTime() - started) / 1_000_000;

        assertThat(plan.options()).isNotEmpty().hasSizeLessThanOrEqualTo(5);
        assertThat(plan.options()).anyMatch(CartOption::singleStore);
        assertThat(millis).as("NFR-06: cart optimization ≤ 1 s").isLessThan(1000);
    }

    // ------------------------------------------------------------------------------------------------

    private static List<String> stores(CartOption option) {
        return option.stores().stream().map(s -> s.store().code()).toList();
    }

    private static PurchaseItem item(UUID ingredient, String grams) {
        return new PurchaseItem(UUID.randomUUID(), ingredient, "item", new BigDecimal(grams));
    }

    private static StoreOffer offer(PurchaseStore store, UUID ingredient, String packGrams, String price) {
        return new StoreOffer(UUID.randomUUID(), store.id(), ingredient, "product", new BigDecimal(packGrams),
                new BigDecimal(price), "https://example.com/" + store.code());
    }

    private static PurchaseStore offline(String code) {
        return new PurchaseStore(UUID.randomUUID(), code, code, false, null, null, null);
    }

    private static PurchaseStore online(String code, String fee, String freeFrom, String minOrder) {
        return new PurchaseStore(UUID.randomUUID(), code, code, true, decimal(fee), decimal(freeFrom),
                decimal(minOrder));
    }

    private static BigDecimal decimal(String value) {
        return value == null ? null : new BigDecimal(value);
    }
}
