package org.smart.meal.pricing.sync;

import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.smart.meal.pricing.PricesUpdated;
import org.smart.meal.pricing.domain.FailureKind;
import org.smart.meal.pricing.domain.ScrapeRun;
import org.smart.meal.pricing.domain.ScrapeRun.Trigger;
import org.smart.meal.pricing.domain.ScrapeRunRepository;
import org.smart.meal.pricing.domain.Store;
import org.smart.meal.pricing.domain.StoreRepository;
import org.smart.meal.pricing.domain.WineSelection;
import org.smart.meal.pricing.scraper.AttemptStats;
import org.smart.meal.pricing.scraper.ProductImportFilter;
import org.smart.meal.pricing.scraper.ScrapedProduct;
import org.smart.meal.pricing.scraper.ScraperException;
import org.smart.meal.pricing.scraper.StoreScraper;
import org.smart.meal.pricing.scraper.StoreScraperRegistry;
import org.smart.meal.pricing.scraper.WoltCardAudit;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Synchronization of one store (docs/domain/pricing.md, ADR-5):
 * {@code scrape_run RUNNING} → scraper → {@code store_product_snapshot} → sanity check → new and returned →
 * disappeared → prices + history (one transaction) → {@code SUCCESS} + {@link PricesUpdated}.
 * A scraper error marks the run {@code FAILED}, a failed sanity check {@code ABORTED}; products are not
 * changed in both cases. A completed snapshot survives an aborted diff (NFR-05).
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
    private final RunStatistics statistics;
    private final MeterRegistry meters;
    private final WoltCardAudit audit;

    public StoreSyncService(StoreScraperRegistry scrapers, StoreRepository stores, ScrapeRunRepository runs,
                            SyncSteps steps, PricingProperties properties, TransactionTemplate transactions,
                            ApplicationEventPublisher events, ProductImportFilter filter, Clock clock,
                            RunStatistics statistics, MeterRegistry meters, WoltCardAudit audit) {
        this.audit = audit;
        this.statistics = statistics;
        this.meters = meters;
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
        return sync(storeCode, null, Trigger.MANUAL);
    }

    SyncOutcome scheduled(String storeCode, WoltAttempt attempt) {
        return sync(storeCode, attempt, attempt == null ? Trigger.SCHEDULED : Trigger.WOLT_NIGHT);
    }

    private SyncOutcome sync(String storeCode, WoltAttempt attempt, Trigger trigger) {
        StoreScraper scraper = scrapers.find(storeCode)
                .orElseThrow(() -> new IllegalArgumentException("No scraper for store " + storeCode));
        return sync(scraper, attempt, trigger);
    }

    /** Synchronizes the store with the given scraper (tests, manual re-runs). */
    public SyncOutcome sync(StoreScraper scraper) {
        return sync(scraper, null, Trigger.MANUAL);
    }

    private SyncOutcome sync(StoreScraper scraper, WoltAttempt attempt, Trigger trigger) {
        Store store = stores.findByCode(scraper.storeCode())
                .orElseThrow(() -> new IllegalArgumentException("Unknown store " + scraper.storeCode()));
        if (!store.isEnabled() || !properties.enabled(store.getCode())) {
            throw new IllegalStateException("Store " + store.getCode() + " is disabled");
        }
        // The JDBC snapshot references this JPA row, including when we join an existing transaction.
        Instant deadline = attempt == null ? Instant.MAX : attempt.deadline();
        ScrapeRun runToStart = new ScrapeRun(store.getId(), OffsetDateTime.now(clock), trigger);
        if (attempt != null) {
            runToStart.assignWoltAttempt(attempt.night(), attempt.number(), attempt.window().name());
        }
        transactions.executeWithoutResult(tx -> runs.saveAndFlush(runToStart));
        UUID runId = runToStart.getId();
        log.info("Sync of store {} started, run {}", store.getCode(), runId);

        var stats = new AttemptStats(meters, store.getWoltSlug() != null, attempt == null
                ? WoltCardAudit.Sample.NONE : audit.forNight(attempt.night(), store.getWoltSlug(), runId));
        StoreScraper.Catalogue catalogue;
        List<ScrapedProduct> products;
        try {
            catalogue = scraper.catalogue(deadline, stats);
            stats.stage(AttemptStats.Stage.FILTER);
            products = eligibleProducts(catalogue.products(), store.getCode(), stats);
            if (Thread.currentThread().isInterrupted() || !clock.instant().isBefore(deadline)) {
                throw new ScraperException(FailureKind.INTERRUPTED, "Download interrupted");
            }
        } catch (Exception e) {
            FailureKind kind = switch (e) {
                case ScraperException failure -> failure.kind();
                case DataAccessException ignored -> FailureKind.DATABASE;
                case IOException ignored -> stats.getStage() == AttemptStats.Stage.PARSE
                        ? FailureKind.PARSE : FailureKind.NETWORK;
                default -> FailureKind.PARSE;
            };
            // Release the interrupt while recording the outcome, then propagate it to the caller.
            boolean interrupted = Thread.interrupted();
            try {
                return fail(runId, stats, kind, e);
            } finally {
                if (interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
        }

        SyncOutcome outcome;
        try {
            stats.stage(AttemptStats.Stage.SNAPSHOT);
            transactions.executeWithoutResult(tx -> {
                steps.insertSnapshot(runId, store.getId(), products);
                statistics.download(runId, stats);
            });
            stats.stage(AttemptStats.Stage.SANITY);
            outcome = transactions.execute(tx -> diff(store, runId, products, catalogue, stats));
        } catch (RuntimeException e) {
            outcome = fail(runId, stats, FailureKind.DATABASE, e);
        }
        log.info("Sync of store {} finished: {}", store.getCode(), outcome);
        return outcome;
    }

    /** Sanity check and the diff steps, all in the caller's transaction. */
    private SyncOutcome diff(Store store, UUID runId, List<ScrapedProduct> products, StoreScraper.Catalogue catalogue,
                             AttemptStats stats) {
        ScrapeRun run = runs.findById(runId).orElseThrow();
        int found = products.size();
        int active = steps.countActive(store.getId());
        int missing = steps.countMissing(store.getId(), runId);
        Optional<String> violation = SanityCheck.violation(found, active, missing,
                properties.sync().maxDisappearRatio());
        if (violation.isPresent()) {
            log.error("Sync of store {} aborted, nothing changed: {}", store.getCode(), violation.get());
            run.abort(found, violation.get(), OffsetDateTime.now(clock));
            statistics.error(run, stats);
            return outcome(run);
        }

        OffsetDateTime now = OffsetDateTime.now(clock);
        stats.stage(AttemptStats.Stage.APPLY);
        statistics.compare(runId);
        int inserted = steps.insertNew(runId, now);
        int returned = steps.restoreReturned(runId);
        int added = inserted + returned;
        int removed = catalogue.temporarilyClosed() ? 0 : steps.markMissing(store.getId(), runId);
        int priceChanged = steps.updatePrices(runId, now);
        steps.refreshSeen(runId, now);
        steps.matchWines(store.getId(), products);
        if (catalogue.minimumOrder() != null) {
            steps.updateMinimumOrder(store.getId(), catalogue.minimumOrder());
        }
        statistics.catalog(runId, inserted, returned);
        run.succeed(found, added, removed, priceChanged, OffsetDateTime.now(clock));
        events.publishEvent(new PricesUpdated(store.getId(), store.getCode(), runId, added, removed, priceChanged));
        return outcome(run);
    }

    private SyncOutcome fail(UUID runId, AttemptStats stats, FailureKind kind, Exception failure) {
        String reason = RunStatistics.reason(failure, kind);
        log.error("Run {} failed at {}: {}", runId, stats.getStage(), reason);
        return transactions.execute(tx -> {
            ScrapeRun run = runs.findById(runId).orElseThrow();
            run.fail(kind, reason, OffsetDateTime.now(clock));
            statistics.download(runId, stats);
            statistics.error(run, stats);
            return outcome(run);
        });
    }

    /** A product listed twice (several categories of the source) is kept once, the first eligible occurrence wins. */
    private List<ScrapedProduct> eligibleProducts(List<ScrapedProduct> scraped, String storeCode,
                                                  AttemptStats stats) {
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
        var selected = WineSelection.select(byId.values(), LocalDate.now(clock));
        int skipped = excluded + byId.size() - selected.size();
        int duplicates = scraped.size() - excluded - byId.size();
        log.info("Store {}: excluded {} before snapshot, ignored {} duplicates, unrecognized categories: {}",
                storeCode, skipped, duplicates, unknown);
        stats.products(selected.size(), skipped, duplicates);
        return selected;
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
