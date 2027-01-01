package org.smart.meal.optimization;

import org.smart.meal.identity.WineTier;
import org.smart.meal.optimization.domain.CartLine;

import java.math.BigDecimal;
import java.util.UUID;

/** Alternative for exactly the same shopping item in this store, priced for the entire list. */
public record ProductOption(UUID productId, String productName, BigDecimal packGrams, BigDecimal packMl,
                            BigDecimal packPrice, int packs, BigDecimal cost, WineTier wineTier,
                            BigDecimal pricePer750Ml) {
    static ProductOption from(CartLine line) {
        var offer = line.offer();
        return new ProductOption(offer.productId(), offer.name(), offer.packGrams(), offer.packMl(),
                offer.price(), line.packs(), line.cost(), offer.wineTier(),
                offer.pricePer750Ml());
    }
}
