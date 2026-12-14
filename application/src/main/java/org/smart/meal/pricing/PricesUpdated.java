package org.smart.meal.pricing;

import java.util.UUID;

/**
 * A store synchronization run finished successfully: products and prices of the store are up to date.
 * Published in the transaction of the sync (outbox, ADR-9); triggers translation and matching of new
 * products and the recalculation of meal costs and recipe availability.
 *
 * @param added        new products plus products that appeared again
 * @param removed      products that disappeared from the store (marked {@code is_deleted})
 * @param priceChanged active products whose regular or promo price changed
 */
public record PricesUpdated(UUID storeId, String storeCode, UUID runId, int added, int removed, int priceChanged) {
}
