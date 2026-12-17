package org.smart.meal.pricing.sync;

import net.javacrumbs.shedlock.core.LockConfiguration;
import net.javacrumbs.shedlock.core.LockingTaskExecutor;
import org.smart.meal.pricing.domain.Store;
import org.smart.meal.pricing.domain.StoreRepository;
import org.smart.meal.pricing.scraper.StoreScraperRegistry;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Runs a store sync under the ShedLock lock {@code pricing-sync-<code>}, shared by the schedule and manual runs,
 * so a store is never synchronized twice at the same time (NFR-04).
 */
@Component
public class StoreSyncRunner {

    // KeepAliveLockProvider renews this lease every 30 s, including through the longer autumn window.
    static final Duration WOLT_LEASE = Duration.ofMinutes(1);
    static final Duration LOCK_AT_LEAST_FOR = Duration.ofMinutes(1);

    private final StoreScraperRegistry scrapers;
    private final StoreRepository stores;
    private final StoreSyncService sync;
    private final LockingTaskExecutor locks;
    private final PricingProperties properties;

    public StoreSyncRunner(StoreScraperRegistry scrapers, StoreRepository stores, StoreSyncService sync,
                           LockingTaskExecutor locks, PricingProperties properties) {
        this.scrapers = scrapers;
        this.stores = stores;
        this.sync = sync;
        this.locks = locks;
        this.properties = properties;
    }

    /** Codes of the stores that have a scraper. */
    public List<String> storeCodes() {
        return scrapers.codes();
    }

    List<String> enabledStoreCodes() {
        return stores.findAllByEnabledTrueOrderByCode().stream().map(Store::getCode)
                .filter(this::hasScraper).filter(properties::enabled).toList();
    }

    /** The store has a scraper, is enabled in the configuration and in {@code store}. */
    public boolean canSync(String storeCode) {
        return hasScraper(storeCode)
                && properties.enabled(storeCode)
                && stores.findByCode(storeCode.toUpperCase(Locale.ROOT)).map(Store::isEnabled).orElse(false);
    }

    boolean isWolt(String storeCode) {
        return scrapers.isWolt(storeCode);
    }

    public boolean hasScraper(String storeCode) {
        return scrapers.find(storeCode).isPresent();
    }

    /** Manual run: the lock is released as soon as the sync ends. Empty when a sync of the store is running. */
    public Optional<SyncOutcome> runNow(String storeCode) {
        return runLocked(storeCode, false, null);
    }

    /**
     * Scheduled run: the lock is held at least {@link #LOCK_AT_LEAST_FOR}, so instances with slightly different
     * clocks do not repeat the same scheduled sync. Empty when a sync of the store is running.
     */
    public Optional<SyncOutcome> runScheduled(String storeCode) {
        return !isWolt(storeCode) && canSync(storeCode)
                ? runLocked(storeCode, true, null) : Optional.empty();
    }

    Optional<SyncOutcome> runNight(String code, WoltAttempt attempt) {
        return isWolt(code) && canSync(code) ? runLocked(code, true, attempt) : Optional.empty();
    }

    private Optional<SyncOutcome> runLocked(String storeCode, boolean scheduled, WoltAttempt attempt) {
        Duration lockAtLeastFor = scheduled && attempt == null ? LOCK_AT_LEAST_FOR : Duration.ZERO;
        String code = storeCode.toUpperCase(Locale.ROOT);
        LockConfiguration lock = new LockConfiguration(Instant.now(), "pricing-sync-" + code.toLowerCase(Locale.ROOT),
                isWolt(code) ? WOLT_LEASE : properties.sync().lockAtMostFor(), lockAtLeastFor);
        try {
            LockingTaskExecutor.TaskResult<SyncOutcome> result = locks.executeWithLock(
                    () -> scheduled ? sync.scheduled(code, attempt) : sync.sync(code), lock);
            return result.wasExecuted() ? Optional.ofNullable(result.getResult()) : Optional.empty();
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException("Sync of store " + code + " failed", e);
        }
    }
}
