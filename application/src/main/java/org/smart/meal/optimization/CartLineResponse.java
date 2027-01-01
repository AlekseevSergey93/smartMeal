package org.smart.meal.optimization;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * A position of the list bought as packs of one product.
 *
 * @param itemName    ingredient name in the requested locale
 * @param grams       needed weight, {@code null} when unknown (one pack is bought)
 * @param productName product name in the requested locale (English or the source name until translated)
 * @param packGrams   weight of one pack, {@code null} when unknown
 * @param packPrice   effective price of one pack today
 * @param cost        packs × pack price
 * @param url         product page on the store site, {@code null} when unknown
 */
public record CartLineResponse(UUID shoppingItemId, String itemName, BigDecimal grams, UUID productId,
                               String productName, BigDecimal packGrams, int packs, BigDecimal packPrice,
                               BigDecimal cost, String url, BigDecimal packMl,
                               BigDecimal neededMl, BigDecimal usedCost, BigDecimal remainingMl,
                               List<ProductOption> alternatives) {
}
