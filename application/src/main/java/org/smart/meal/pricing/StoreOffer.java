package org.smart.meal.pricing;

import org.smart.meal.identity.WineTier;
import org.smart.meal.pricing.domain.WineSelection;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * A product of a purchase store that counts as an ingredient (matched automatically or by a person, on sale).
 *
 * @param name      product name in the requested locale (English, then the source name when not translated)
 * @param packGrams weight of one pack in grams, {@code null} when the pack is unknown or cannot be converted
 * @param price     effective price of one pack today (promotion included), EUR
 * @param url       product page on the store site, {@code null} when unknown
 */
public record StoreOffer(
        UUID productId,
        UUID storeId,
        UUID ingredientId,
        String name,
        BigDecimal packGrams,
        BigDecimal price,
        String url,
        BigDecimal packMl,
        WineTier wineTier
) {
    public BigDecimal pricePer750Ml() {
        return wineTier == null ? null : WineSelection.perBottle(price, packMl);
    }

    public StoreOffer(UUID productId, UUID storeId, UUID ingredientId, String name, BigDecimal packGrams,
                      BigDecimal price, String url) {
        this(productId, storeId, ingredientId, name, packGrams, price, url, null, null);
    }
}
