package org.smart.meal.optimization;

import java.math.BigDecimal;
import java.util.List;

/**
 * What to buy in one store.
 *
 * @param online    the order is delivered; otherwise the store is visited in person
 * @param storeCost delivery included in the comparison or the visit penalty
 * @param feesExcluded delivery and service fees are excluded from this quote
 */
public record StoreCartResponse(String storeCode, String storeName, boolean online, BigDecimal goods,
                                BigDecimal storeCost, boolean feesExcluded, List<CartLineResponse> lines) {
}
