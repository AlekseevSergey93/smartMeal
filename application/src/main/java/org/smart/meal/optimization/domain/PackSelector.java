package org.smart.meal.optimization.domain;

import org.smart.meal.pricing.StoreOffer;
import org.smart.meal.shopping.PurchaseItem;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;
import java.util.Comparator;
import java.util.Optional;

/**
 * Cheapest way to buy a position in one store: for each product the smallest number of packs covering the
 * need (300 g with a 1 kg pack → 1 pack), then the product with the lowest cost. Packs of different products
 * are not combined.
 * <p>
 * A position without a known weight needs one pack of any product. When the weight is known, products whose
 * pack cannot be converted to grams are not used: the number of packs would be a guess.
 */
public final class PackSelector {

    private PackSelector() {
    }

    public static Optional<CartLine> cheapest(PurchaseItem item, Collection<StoreOffer> offers) {
        return offers.stream()
                .map(offer -> line(item, offer))
                .flatMap(Optional::stream)
                .min(Comparator.comparing(CartLine::cost)
                        .thenComparing(PackSelector::boughtGrams, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(line -> line.offer().productId()));
    }

    public static Optional<CartLine> line(PurchaseItem item, StoreOffer offer) {
        int packs;
        if (item.grams() == null || item.grams().signum() <= 0) {
            packs = 1;
        } else if (offer.packGrams() == null || offer.packGrams().signum() <= 0) {
            return Optional.empty();
        } else {
            packs = item.grams().divide(offer.packGrams(), 0, RoundingMode.CEILING).intValueExact();
        }
        return Optional.of(new CartLine(item, offer, packs, offer.price().multiply(BigDecimal.valueOf(packs))));
    }

    /** Fewer leftovers first when the cost is the same. */
    private static BigDecimal boughtGrams(CartLine line) {
        return line.offer().packGrams() == null ? null
                : line.offer().packGrams().multiply(BigDecimal.valueOf(line.packs()));
    }
}
