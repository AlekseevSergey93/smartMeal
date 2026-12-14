package org.smart.meal.pricing.sync;

import net.javacrumbs.shedlock.core.LockConfiguration;
import net.javacrumbs.shedlock.core.LockingTaskExecutor;
import net.javacrumbs.shedlock.core.DefaultLockingTaskExecutor;
import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.core.SimpleLock;
import org.junit.jupiter.api.Test;
import org.smart.meal.pricing.domain.RunStatus;
import org.smart.meal.pricing.domain.Store;
import org.smart.meal.pricing.domain.StoreRepository;
import org.smart.meal.pricing.scraper.ScrapedProduct;
import org.smart.meal.pricing.scraper.StoreScraper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class StoreSyncRunnerTest {

    private final StoreSyncService sync = mock(StoreSyncService.class);
    private final FakeLockProvider lockProvider = new FakeLockProvider();
    private final LockingTaskExecutor locks = new DefaultLockingTaskExecutor(lockProvider);
    private final StoreRepository stores = mock(StoreRepository.class);
    private final PricingProperties properties = new PricingProperties(
            new PricingProperties.Sync("0 0 4 * * *", 0.2, Duration.ofDays(14), Duration.ofHours(2)),
            Map.of("lidl", new PricingProperties.StoreSettings(false, null)), null, null);
    private final StoreSyncRunner runner = new StoreSyncRunner(
            List.of(scraper("METRO"), scraper("LIDL"), scraper("OFF")), stores, sync, locks, properties);

    @Test
    void storeCanBeSyncedWhenItHasAScraperAndIsEnabledEverywhere() {
        Store enabled = store(true);
        Store disabled = store(false);
        given(stores.findByCode("METRO")).willReturn(Optional.of(enabled));
        given(stores.findByCode("LIDL")).willReturn(Optional.of(enabled));
        given(stores.findByCode("OFF")).willReturn(Optional.of(disabled));

        assertThat(runner.canSync("metro")).isTrue();
        assertThat(runner.canSync("LIDL")).as("disabled in the configuration").isFalse();
        assertThat(runner.canSync("OFF")).as("disabled in the database").isFalse();
        assertThat(runner.canSync("ALPHAMEGA")).as("no scraper").isFalse();
    }

    @Test
    void runHoldsTheStoreLock() {
        SyncOutcome outcome = new SyncOutcome(UUID.randomUUID(), RunStatus.SUCCESS, 1, 1, 0, 0, null);
        given(sync.sync("METRO")).willReturn(outcome);

        assertThat(runner.runNow("METRO")).contains(outcome);
        assertThat(runner.runScheduled("METRO")).contains(outcome);

        LockConfiguration manual = lockProvider.requested.get(0);
        LockConfiguration scheduled = lockProvider.requested.get(1);
        assertThat(manual.getName()).isEqualTo("pricing-sync-metro");
        assertThat(manual.getLockAtMostFor()).isEqualTo(Duration.ofHours(2));
        // a manual run releases the lock at once; a scheduled one holds it at least a minute against clock skew
        assertThat(manual.getLockAtLeastFor()).isZero();
        assertThat(scheduled.getName()).isEqualTo("pricing-sync-metro");
        assertThat(scheduled.getLockAtLeastFor()).isEqualTo(Duration.ofMinutes(1));
        assertThat(lockProvider.released).isEqualTo(2);
    }

    @Test
    void heldLockMeansNoRun() {
        lockProvider.available = false;

        assertThat(runner.runNow("METRO")).isEmpty();
        verifyNoInteractions(sync);
    }

    /** Grants or refuses every lock and records the requests. */
    private static final class FakeLockProvider implements LockProvider {

        private final List<LockConfiguration> requested = new ArrayList<>();
        private boolean available = true;
        private int released;

        @Override
        public Optional<SimpleLock> lock(LockConfiguration configuration) {
            requested.add(configuration);
            return available ? Optional.of(() -> released++) : Optional.empty();
        }
    }

    private static Store store(boolean enabled) {
        Store store = mock(Store.class);
        given(store.isEnabled()).willReturn(enabled);
        return store;
    }

    private static StoreScraper scraper(String code) {
        return new StoreScraper() {
            @Override
            public String storeCode() {
                return code;
            }

            @Override
            public List<ScrapedProduct> scrape() {
                return List.of();
            }
        };
    }
}
