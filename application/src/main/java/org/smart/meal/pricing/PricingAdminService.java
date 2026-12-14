package org.smart.meal.pricing;

import org.smart.meal.pricing.sync.StoreSyncRunner;
import org.smart.meal.pricing.sync.SyncOutcome;
import org.springframework.stereotype.Service;

import java.util.Locale;

/** Administrative operations of pricing: a store synchronization on demand. */
@Service
public class PricingAdminService {

    private final StoreSyncRunner runner;

    public PricingAdminService(StoreSyncRunner runner) {
        this.runner = runner;
    }

    /**
     * Synchronizes the store now, synchronously, under the same lock as the scheduled sync.
     *
     * @throws StoreNotFoundException      no store with a scraper has this code
     * @throws StoreSyncConflictException  the store is disabled, or its sync is running
     */
    public StoreSyncResponse syncNow(String storeCode) {
        if (!runner.hasScraper(storeCode)) {
            throw new StoreNotFoundException(storeCode);
        }
        if (!runner.canSync(storeCode)) {
            throw new StoreSyncConflictException("Store " + storeCode + " is disabled");
        }
        SyncOutcome outcome = runner.runNow(storeCode)
                .orElseThrow(() -> new StoreSyncConflictException("A sync of store " + storeCode + " is running"));
        return new StoreSyncResponse(outcome.runId(), storeCode.toUpperCase(Locale.ROOT), outcome.status().name(),
                outcome.itemsFound(), outcome.added(), outcome.removed(), outcome.priceChanged(), outcome.error());
    }
}
