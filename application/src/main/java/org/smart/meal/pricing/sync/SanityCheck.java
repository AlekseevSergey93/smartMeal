package org.smart.meal.pricing.sync;

import java.util.Optional;

/**
 * Protection against a broken scraper (NFR-03): an empty result or too many disappeared products abort the
 * run before anything is changed.
 */
final class SanityCheck {

    private SanityCheck() {
    }

    /**
     * @param found    products in the snapshot
     * @param active   products of the store not marked deleted before the run
     * @param missing  of them, not found in the snapshot
     * @return the reason to abort, empty when the run may continue
     */
    static Optional<String> violation(int found, int active, int missing, double maxDisappearRatio) {
        if (found == 0) {
            return Optional.of("Scrape is empty");
        }
        if (active > 0 && (double) missing / active > maxDisappearRatio) {
            return Optional.of("%d of %d active products disappeared, more than %.0f%%"
                    .formatted(missing, active, maxDisappearRatio * 100));
        }
        return Optional.empty();
    }
}
