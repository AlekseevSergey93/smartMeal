package org.smart.meal.pricing.sync;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.smart.meal.pricing.PricesUpdated;
import org.smart.meal.pricing.domain.FailureKind;
import org.smart.meal.pricing.domain.ScrapeRun;
import org.smart.meal.pricing.domain.ScrapeRunRepository;
import org.smart.meal.pricing.domain.Store;
import org.smart.meal.pricing.domain.StoreRepository;
import org.smart.meal.pricing.scraper.ProductImportFilter;
import org.smart.meal.pricing.scraper.ScrapedProduct;
import org.smart.meal.pricing.scraper.ScraperException;
import org.smart.meal.pricing.scraper.StoreScraper;
import org.smart.meal.pricing.scraper.StoreScraperRegistry;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Synchronization of one store (docs/domain/pricing.md, ADR-5):
 * {@code scrape_run RUNNING} → scraper → {@code store_product_snapshot} → sanity check → new and returned →
 * disappeared → prices + history (one transaction) → {@code SUCCESS} + {@link PricesUpdated}.
 * A scraper error marks the run {@code FAILED}, a failed sanity check {@code ABORTED}; products are not
 * changed in both cases. The snapshot is kept in every case for re-processing (NFR-05).
 */
@Service
public class StoreSyncService {

    private static final Logger log = LoggerFactory.getLogger(StoreSyncService.class);

    private final StoreScraperRegistry scrapers;
    private final StoreRepository stores;
    private final ScrapeRunRepository runs;
    private final SyncSteps steps;
    private final PricingProperties properties;
    private final ProductImportFilter filter;
    private final TransactionTemplate transactions;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public StoreSyncService(StoreScraperRegistry scrapers, StoreRepository stores, ScrapeRunRepository runs,
                            SyncSteps steps, PricingProperties properties, TransactionTemplate transactions,
                            ApplicationEventPublisher events, ProductImportFilter filter, Clock clock) {
        this.clock = clock;
        this.scrapers = scrapers;
        this.stores = stores;
        this.runs = runs;
        this.steps = steps;
        this.properties = properties;
        this.filter = filter;
        this.transactions = transactions;
        this.events = events;
    }

    /** Synchronizes the store with its scraper; never throws for scraper or sanity problems (see the run). */
    public SyncOutcome sync(String storeCode) {
        return sync(storeCode, null);
    }

    SyncOutcome sync(String storeCode, WoltAttempt attempt) {
        StoreScraper scraper = scrapers.find(storeCode)
                .orElseThrow(() -> new IllegalArgumentException("No scraper for store " + storeCode));
        return sync(scraper, attempt);
    }

    /** Synchronizes the store with the given scraper (tests, manual re-runs). */
    public SyncOutcome sync(StoreScraper scraper) {
        return sync(scraper, null);
    }

    private SyncOutcome sync(StoreScraper scraper, WoltAttempt attempt) {
        Store store = stores.findByCode(scraper.storeCode())
                .orElseThrow(() -> new IllegalArgumentException("Unknown store " + scraper.storeCode()));
        if (!store.isEnabled() || !properties.enabled(store.getCode())) {
            throw new IllegalStateException("Store " + store.getCode() + " is disabled");
        }
        // The JDBC snapshot references this JPA row, including when we join an existing transaction.
        Instant deadline = attempt == null ? Instant.MAX : attempt.deadline();
        ScrapeRun runToStart = new ScrapeRun(store.getId(), OffsetDateTime.now(clock));
        if (attempt != null) {
            runToStart.assignWoltAttempt(attempt.night(), attempt.number(), attempt.window().name());
        }
        transactions.executeWithoutResult(tx -> runs.saveAndFlush(runToStart));
        UUID runId = runToStart.getId();
        log.info("Sync of store {} started, run {}", store.getCode(), runId);

        StoreScraper.Catalogue catalogue;
        List<ScrapedProduct> products;
        try {
            catalogue = scraper.catalogue(deadline);
            products = eligibleProducts(catalogue.products(), store.getCode());
            if (Thread.currentThread().isInterrupted() || !clock.instant().isBefore(deadline)) {
                throw new ScraperException(FailureKind.INTERRUPTED, "Download interrupted");
            }
        } catch (Exception e) {
            log.error("Scraper of store {} failed, run {}", store.getCode(), runId, e);
            FailureKind kind = switch (e) {
                case ScraperException failure -> failure.kind();
                case DataAccessException ignored -> FailureKind.DATABASE;
                case IOException ignored -> FailureKind.NETWORK;
                default -> FailureKind.PARSE;
            };
            // Release the interrupt while recording the outcome, then propagate it to the caller.
            boolean interrupted = Thread.interrupted();
            try {
                return finish(runId, run -> run.fail(kind, "Scraper failed: " + describe(e), OffsetDateTime.now(clock)));
            } finally {
                if (interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
        }

        SyncOutcome outcome;
        try {
            transactions.executeWithoutResult(tx -> steps.insertSnapshot(runId, store.getId(), products));
            outcome = transactions.execute(tx -> diff(store, runId, products.size(), catalogue));
        } catch (RuntimeException e) {
            log.error("Sync of store {} failed, run {}: no changes saved", store.getCode(), runId, e);
            outcome = finish(runId, run -> run.fail(FailureKind.DATABASE,
                    "Sync failed: " + describe(e), OffsetDateTime.now(clock)));
        }
        deleteOldSnapshots();
        log.info("Sync of store {} finished: {}", store.getCode(), outcome);
        return outcome;
    }

    /** Sanity check and the diff steps, all in the caller's transaction. */
    private SyncOutcome diff(Store store, UUID runId, int found, StoreScraper.Catalogue catalogue) {
        ScrapeRun run = runs.findById(runId).orElseThrow();
        int active = steps.countActive(store.getId());
        int missing = steps.countMissing(store.getId(), runId);
        Optional<String> violation = SanityCheck.violation(found, active, missing,
                properties.sync().maxDisappearRatio());
        if (violation.isPresent()) {
            log.error("Sync of store {} aborted, nothing changed: {}", store.getCode(), violation.get());
            run.abort(found, violation.get(), OffsetDateTime.now(clock));
            return outcome(run);
        }

        OffsetDateTime now = OffsetDateTime.now(clock);
        int added = steps.insertNew(runId, now) + steps.restoreReturned(runId);
        int removed = catalogue.temporarilyClosed() ? 0 : steps.markMissing(store.getId(), runId);
        int priceChanged = steps.updatePrices(runId, now);
        steps.refreshSeen(runId, now);
        if (catalogue.minimumOrder() != null) {
            steps.updateMinimumOrder(store.getId(), catalogue.minimumOrder());
        }
        run.succeed(found, added, removed, priceChanged, OffsetDateTime.now(clock));
        events.publishEvent(new PricesUpdated(store.getId(), store.getCode(), runId, added, removed, priceChanged));
        return outcome(run);
    }

    private SyncOutcome finish(UUID runId, Consumer<ScrapeRun> change) {
        return transactions.execute(tx -> {
            ScrapeRun run = runs.findById(runId).orElseThrow();
            change.accept(run);
            return outcome(run);
        });
    }

    /** Old snapshots are only diagnostics: a failure to delete them does not affect the run. */
    private void deleteOldSnapshots() {
        try {
            int deleted = transactions.execute(tx -> steps.deleteSnapshotsBefore(
                    OffsetDateTime.now(clock).minus(properties.sync().snapshotRetention())));
            if (deleted > 0) {
                log.info("Deleted {} snapshot rows older than {}", deleted, properties.sync().snapshotRetention());
            }
        } catch (RuntimeException e) {
            log.warn("Old snapshots were not deleted", e);
        }
    }

    /** A product listed twice (several categories of the source) is kept once, the first eligible occurrence wins. */
    private List<ScrapedProduct> eligibleProducts(List<ScrapedProduct> scraped, String storeCode) {
        Map<String, ScrapedProduct> byId = new LinkedHashMap<>();
        Map<String, Integer> unknown = new LinkedHashMap<>();
        int excluded = 0;
        for (ScrapedProduct product : scraped) {
            String category = product.category();
            if (filter.excluded(storeCode, category, product.name())) {
                excluded++;
                continue;
            }
            if (!filter.known(category)) {
                unknown.merge(category == null ? "(missing)" : category, 1, Integer::sum);
            }
            byId.putIfAbsent(product.externalId(), product);
        }
        log.info("Store {}: excluded {} before snapshot, ignored {} duplicates, unrecognized categories: {}",
                storeCode, excluded, scraped.size() - excluded - byId.size(), unknown);
        return new ArrayList<>(byId.values());
    }

    private static String describe(Exception e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }

    private static SyncOutcome outcome(ScrapeRun run) {
        return new SyncOutcome(run.getId(), run.getStatus(), nullToZero(run.getItemsFound()),
                nullToZero(run.getAdded()), nullToZero(run.getRemoved()), nullToZero(run.getPriceChanged()),
                run.getError(), run.getFailureKind());
    }

    private static int nullToZero(Integer value) {
        return value == null ? 0 : value;
    }
}
