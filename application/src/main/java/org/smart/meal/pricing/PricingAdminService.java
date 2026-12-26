package org.smart.meal.pricing;

import org.smart.meal.pricing.cost.PriceRecalculationService;
import org.smart.meal.pricing.matching.ProductEnrichmentService;
import org.smart.meal.pricing.sync.StoreSyncRunner;
import org.smart.meal.pricing.sync.SyncOutcome;
import org.springframework.stereotype.Service;

import java.util.Locale;

/**
 * Administrative operations of pricing: a store synchronization on demand, matching products again after the
 * ingredient dictionary changed.
 */
@Service
public class PricingAdminService {

    private final StoreSyncRunner runner;
    private final ProductEnrichmentService enrichment;
    private final PriceRecalculationService recalculation;

    public PricingAdminService(StoreSyncRunner runner, ProductEnrichmentService enrichment,
                               PriceRecalculationService recalculation) {
        this.runner = runner;
        this.enrichment = enrichment;
        this.recalculation = recalculation;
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

    /**
     * Matches the automatic decisions ({@code AUTO}, {@code PENDING}) of all stores again with the current
     * dictionary, then recalculates availability scores and portion costs (the Redis cache is replaced as a
     * whole). Synchronous; manual decisions are kept, a repeated run changes no match.
     */
    public ProductRematchResponse rematchProducts() {
        return rematchProducts(null);
    }

    public ProductRematchResponse rematchProducts(String storeCode) {
        ProductEnrichmentService.RematchResult matched = enrichment.rematch(storeCode);
        PriceRecalculationService.Result recalculated = recalculation.recalculate();
        return new ProductRematchResponse(matched.products(), matched.changed(), matched.auto(), matched.pending(),
                recalculated.pricedIngredients(), recalculated.recipesScored(), recalculated.recipesCosted());
    }
}
