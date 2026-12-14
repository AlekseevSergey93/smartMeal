package org.smart.meal.pricing.cost;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.smart.meal.pricing.PricesUpdated;
import org.smart.meal.pricing.matching.ProductEnrichmentService;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Policies on {@link PricesUpdated}: new products are translated and matched, then availability and meal
 * costs are recalculated. Asynchronous after the sync commits (ADR-9); both steps are idempotent, so a
 * repeated delivery only repeats the work.
 */
@Component
class PricesUpdatedListener {

    private static final Logger log = LoggerFactory.getLogger(PricesUpdatedListener.class);

    private final ProductEnrichmentService enrichment;
    private final PriceRecalculationService recalculation;

    PricesUpdatedListener(ProductEnrichmentService enrichment, PriceRecalculationService recalculation) {
        this.enrichment = enrichment;
        this.recalculation = recalculation;
    }

    @ApplicationModuleListener
    void on(PricesUpdated event) {
        ProductEnrichmentService.Result enriched = enrichment.enrich(event.storeId());
        PriceRecalculationService.Result recalculated = recalculation.recalculate();
        log.info("Prices of {} updated: {}, {}", event.storeCode(), enriched, recalculated);
    }
}
