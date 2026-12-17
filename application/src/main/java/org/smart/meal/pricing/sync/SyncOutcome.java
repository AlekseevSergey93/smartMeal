package org.smart.meal.pricing.sync;

import org.smart.meal.pricing.domain.FailureKind;
import org.smart.meal.pricing.domain.RunStatus;

import java.util.UUID;

/** Result of one store synchronization run (as saved in {@code scrape_run}). */
public record SyncOutcome(UUID runId, RunStatus status, int itemsFound, int added, int removed, int priceChanged,
                          String error, FailureKind failureKind) {
}
