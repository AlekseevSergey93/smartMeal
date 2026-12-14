package org.smart.meal.pricing.sync;

import net.javacrumbs.shedlock.core.LockConfiguration;
import net.javacrumbs.shedlock.core.LockingTaskExecutor;
import org.smart.meal.pricing.domain.Store;
import org.smart.meal.pricing.domain.StoreRepository;
import org.smart.meal.pricing.scraper.StoreScraper;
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

    static final Duration LOCK_AT_LEAST_FOR = Duration.ofMinutes(1);

    private final List<StoreScraper> scrapers;
    private final StoreRepository stores;
    private final StoreSyncService sync;
    private final LockingTaskExecutor locks;
    private final PricingProperties properties;

    public StoreSyncRunner(List<StoreScraper> scrapers, StoreRepository stores, StoreSyncService sync,
                           LockingTaskExecutor locks, PricingProperties properties) {
        this.scrapers = scrapers;
        this.stores = stores;
        this.sync = sync;
        this.locks = locks;
        this.properties = properties;
    }

    /** Codes of the stores that have a scraper. */
    public List<String> storeCodes() {
        return scrapers.stream().map(StoreScraper::storeCode).toList();
    }

    /** The store has a scraper, is enabled in the configuration and in {@code store}. */
    public boolean canSync(String storeCode) {
        return scraper(storeCode).isPresent()
                && properties.enabled(storeCode)
                && stores.findByCode(storeCode.toUpperCase(Locale.ROOT)).map(Store::isEnabled).orElse(false);
    }

    public boolean hasScraper(String storeCode) {
        return scraper(storeCode).isPresent();
    }

    /** Manual run: the lock is released as soon as the sync ends. Empty when a sync of the store is running. */
    public Optional<SyncOutcome> runNow(String storeCode) {
        return runLocked(storeCode, Duration.ZERO);
    }

    /**
     * Scheduled run: the lock is held at least {@link #LOCK_AT_LEAST_FOR}, so instances with slightly different
     * clocks do not repeat the same scheduled sync. Empty when a sync of the store is running.
     */
    public Optional<SyncOutcome> runScheduled(String storeCode) {
        return runLocked(storeCode, LOCK_AT_LEAST_FOR);
    }

    private Optional<SyncOutcome> runLocked(String storeCode, Duration lockAtLeastFor) {
        String code = storeCode.toUpperCase(Locale.ROOT);
        LockConfiguration lock = new LockConfiguration(Instant.now(), "pricing-sync-" + code.toLowerCase(Locale.ROOT),
                properties.sync().lockAtMostFor(), lockAtLeastFor);
        try {
            LockingTaskExecutor.TaskResult<SyncOutcome> result = locks.executeWithLock(() -> sync.sync(code), lock);
            return result.wasExecuted() ? Optional.ofNullable(result.getResult()) : Optional.empty();
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException("Sync of store " + code + " failed", e);
        }
    }

    private Optional<StoreScraper> scraper(String storeCode) {
        return scrapers.stream().filter(s -> s.storeCode().equalsIgnoreCase(storeCode)).findFirst();
    }
}
