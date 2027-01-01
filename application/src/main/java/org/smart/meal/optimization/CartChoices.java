package org.smart.meal.optimization;

import org.smart.meal.identity.WineTier;
import org.smart.meal.optimization.domain.CartLine;
import org.smart.meal.optimization.domain.PackSelector;
import org.smart.meal.pricing.StoreOffer;
import org.smart.meal.pricing.StoreOffers;
import org.smart.meal.shopping.PurchaseItem;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Build both the optimizer's candidates and the alternatives from one snapshot of current offers. */
final class CartChoices {
    private static final int MAX_OPTIONS = 5;
    private record Shelf(UUID ingredient, UUID store) {}

    private final Map<Shelf, List<CartLine>> shelves = new HashMap<>();
    private final List<CartOptionsResponse.Selection> selections = new ArrayList<>();
    private final StoreOffers candidates;

    CartChoices(List<PurchaseItem> items, StoreOffers offers, Map<UUID, UUID> saved, WineTier tier) {
        Map<UUID, PurchaseItem> byIngredient = new HashMap<>();
        for (PurchaseItem item : items) {
            if (item.ingredientId() != null) byIngredient.put(item.ingredientId(), item);
        }
        Map<UUID, StoreOffer> pinned = new HashMap<>();
        Map<Shelf, Integer> distances = new HashMap<>();
        for (StoreOffer offer : offers.offers()) {
            PurchaseItem item = byIngredient.get(offer.ingredientId());
            if (item == null) continue;
            PackSelector.line(item, offer).ifPresent(line -> {
                var key = new Shelf(offer.ingredientId(), offer.storeId());
                shelves.computeIfAbsent(key, ignored -> new ArrayList<>()).add(line);
                if (offer.wineTier() != null) {
                    distances.merge(key, distance(tier, offer.wineTier()), Math::min);
                }
                if (offer.productId().equals(saved.get(item.itemId()))) {
                    pinned.put(offer.ingredientId(), offer);
                }
            });
        }
        for (PurchaseItem item : items) {
            UUID product = saved.get(item.itemId());
            if (product != null) {
                selections.add(new CartOptionsResponse.Selection(item.itemId(), item.name(), product,
                        pinned.containsKey(item.ingredientId())));
            }
        }
        // Keep unknown packs in the input for the optimizer's UNKNOWN_PACK diagnostics.
        List<StoreOffer> filtered = new ArrayList<>();
        for (StoreOffer offer : offers.offers()) {
            StoreOffer chosen = pinned.get(offer.ingredientId());
            if (chosen != null) {
                if (chosen.productId().equals(offer.productId())) filtered.add(offer);
            } else if (offer.wineTier() == null || distance(tier, offer.wineTier())
                    == distances.getOrDefault(new Shelf(offer.ingredientId(), offer.storeId()), -1)) {
                filtered.add(offer);
            }
        }
        candidates = new StoreOffers(offers.stores(), filtered);
    }

    /** Prefer the nearest range within each store. Pack selection breaks ties by actual purchase cost. */
    private static int distance(WineTier preferred, WineTier offered) {
        return Math.abs(preferred.ordinal() - offered.ordinal());
    }

    StoreOffers candidates() {
        return candidates;
    }

    List<CartOptionsResponse.Selection> selections() {
        return List.copyOf(selections);
    }

    List<ProductOption> alternatives(CartLine selected) {
        var offer = selected.offer();
        var key = new Shelf(offer.ingredientId(), offer.storeId());
        // Always include the selected product even if it was manually chosen before the latest price change.
        List<CartLine> lines = new ArrayList<>(shelves.get(key));
        lines.sort(Comparator.comparing(CartLine::cost).thenComparing(l -> l.offer().productId()));
        if (lines.size() > MAX_OPTIONS) {
            lines = new ArrayList<>(lines.subList(0, MAX_OPTIONS));
            if (!lines.contains(selected)) lines.set(MAX_OPTIONS - 1, selected);
        }
        return lines.stream().map(ProductOption::from).toList();
    }
}
