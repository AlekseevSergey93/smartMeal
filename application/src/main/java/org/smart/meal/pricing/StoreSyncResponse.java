package org.smart.meal.pricing;

import java.util.UUID;

/**
 * Result of a manual store synchronization.
 *
 * @param status {@code SUCCESS}, {@code ABORTED} (sanity check: nothing changed) or {@code FAILED}
 */
public record StoreSyncResponse(UUID runId, String storeCode, String status, int itemsFound, int added, int removed,
                                int priceChanged, String error) {
}
