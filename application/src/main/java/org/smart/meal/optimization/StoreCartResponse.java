package org.smart.meal.optimization;

import java.math.BigDecimal;
import java.util.List;

/**
 * What to buy in one store.
 *
 * @param online    the order is delivered; otherwise the store is visited in person
 * @param storeCost delivery (0 from the free delivery threshold) or the visit penalty
 */
public record StoreCartResponse(String storeCode, String storeName, boolean online, BigDecimal goods,
                                BigDecimal storeCost, List<CartLineResponse> lines) {
}
