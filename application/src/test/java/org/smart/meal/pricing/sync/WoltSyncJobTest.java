package org.smart.meal.pricing.sync;

import net.javacrumbs.shedlock.core.LockConfiguration;
import net.javacrumbs.shedlock.core.LockProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.smart.meal.TestcontainersConfiguration;
import org.smart.meal.pricing.cost.PriceRecalculationService;
import org.smart.meal.pricing.domain.FailureKind;
import org.smart.meal.pricing.domain.RunStatus;
import org.smart.meal.pricing.matching.ProductEnrichmentService;
import org.smart.meal.pricing.scraper.ScrapedProduct;
import org.smart.meal.pricing.scraper.ScraperException;
import org.smart.meal.pricing.scraper.StoreScraper;
import org.smart.meal.pricing.scraper.StoreScraperRegistry;
import org.smart.meal.pricing.scraper.WoltSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.smart.meal.pricing.sync.WoltWindow.MAIN;
import static org.smart.meal.pricing.sync.WoltWindow.RETRY;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class WoltSyncJobTest {

    private static final String A = "SKLAVENITIS_WOLT_KATHOLIKI";
    private static final String B = "SKLAVENITIS_WOLT_YPSONAS";
    private static final LocalDate NIGHT = LocalDate.of(2026, 12, 17);
    private static final List<ScrapedProduct> PRODUCTS = List.of(
            new ScrapedProduct("item", "Milk", null, null, null, null, BigDecimal.TEN, null, null, null));

    @Autowired private WoltQueue queue;
    @Autowired private RunStatistics statistics;
    @Autowired private StatisticsCleanup cleanup;
    @Autowired private StoreSyncRunner runner;
    @Autowired private PricingProperties properties;
    @Autowired private WoltSource source;
    @Autowired private LockProvider locks;
    @Autowired private JdbcTemplate jdbc;

    @TestConfiguration(proxyBeanMethods = false)
    static class Time {
        @Bean
        @Primary
        Clock testClock() {
            var clock = mock(Clock.class);
            when(clock.instant()).thenReturn(MAIN.start(NIGHT));
            when(clock.getZone()).thenReturn(ZoneOffset.UTC);
            return clock;
        }
    }

    @Autowired private Clock clock;
    @MockitoBean private StoreScraperRegistry registry;
    @MockitoBean private ProductEnrichmentService enrichment;
    @MockitoBean private PriceRecalculationService recalculation;

    private volatile Instant now = MAIN.start(NIGHT);
    private final List<String> calls = new ArrayList<>();
    private Loader loader = (code, deadline) -> PRODUCTS;

    @BeforeEach
    void setUp() {
        when(clock.instant()).thenAnswer(call -> now);
        for (String code : List.of(A, B)) {
            when(registry.isWolt(code)).thenReturn(true);
            when(registry.find(code)).thenReturn(Optional.of(new StoreScraper() {
                @Override
                public String storeCode() {
                    return code;
                }

                @Override
                public List<ScrapedProduct> scrape() {
                    throw new AssertionError("Expected catalogue with deadline");
                }

                @Override
                public Catalogue catalogue(Instant deadline) throws IOException {
                    calls.add(code);
                    return new Catalogue(loader.load(code, deadline), BigDecimal.TEN, false);
                }
            }));
        }
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM scrape_run WHERE store_id IN (SELECT id FROM store WHERE code IN (?, ?))", A, B);
        jdbc.update("DELETE FROM wolt_access_alert");
        jdbc.update("DELETE FROM wolt_queue");
        jdbc.update("DELETE FROM wolt_night");
        jdbc.update("DELETE FROM store_product WHERE store_id IN (SELECT id FROM store WHERE code IN (?, ?))", A, B);
        jdbc.update("UPDATE store SET min_order = NULL WHERE code IN (?, ?)", A, B);
        jdbc.update("UPDATE wolt_source_state SET retry_at = 'epoch', stopped_until = 'epoch', blocked_status = NULL");
    }

    private WoltSyncJob job() {
        return new WoltSyncJob(runner, properties, source, queue, locks, clock, statistics);
    }

    @Test
    void restartSkipsSuccessAndPermanentFailureDoesNotStopTheNextStore() {
        loader = (code, deadline) -> {
            assertThat(deadline).isEqualTo(MAIN.end(NIGHT));
            if (code.equals(A)) {
                throw new ScraperException(FailureKind.NOT_FOUND, "404");
            }
            return PRODUCTS;
        };
        assertThat(job().dispatch()).isEqualTo(MAIN.end(NIGHT));
        assertThat(job().dispatch()).isEqualTo(MAIN.end(NIGHT));
        now = MAIN.end(NIGHT);
        assertThat(job().dispatch()).isEqualTo(RETRY.start(NIGHT));
        now = RETRY.start(NIGHT);
        assertThat(job().dispatch()).isEqualTo(RETRY.end(NIGHT));
        assertThat(calls).containsExactly(A, B);
        now = RETRY.end(NIGHT);
        assertThat(job().dispatch()).isEqualTo(MAIN.start(NIGHT.plusDays(1)));
        job().dispatch();
        assertSummary(1, 1, 0);
    }

    @Test
    void recoversAnOrphanAndAnUnstartedVenueOnlyInTheRetryWindow() {
        queue.plan(NIGHT, List.of(new WoltPlan(A, now, false), new WoltPlan(B, now, false)));
        jdbc.update("""
                INSERT INTO scrape_run (id, store_id, started_at, status, wolt_night, wolt_attempt, wolt_window)
                SELECT gen_random_uuid(), id, ?, 'RUNNING', ?, 1, 'MAIN' FROM store WHERE code = ?""",
                now.atOffset(ZoneOffset.UTC), NIGHT, A);
        now = MAIN.end(NIGHT);
        job().dispatch();
        assertThat(calls).isEmpty();
        now = RETRY.start(NIGHT);
        job().dispatch();
        assertThat(calls).containsExactly(A, B);
        assertThat(jdbc.queryForObject("SELECT failure_kind FROM scrape_run WHERE wolt_window = 'MAIN'", String.class))
                .isEqualTo("INTERRUPTED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM monitoring.errors WHERE stage = 'RECOVERY'",
                Integer.class)).isOne();
        assertThat(jdbc.queryForList("SELECT wolt_attempt FROM scrape_run WHERE wolt_window = 'RETRY'", Integer.class))
                .containsExactlyInAnyOrder(1, 2);
        now = RETRY.end(NIGHT);
        job().dispatch();
        assertSummary(2, 0, 0);
    }

    @Test
    void nightIncludesWorkOfFailedAttemptsButCountsSuccessfulCataloguesOnlyOnce() {
        loader = (code, deadline) -> {
            if (code.equals(A) && deadline.equals(MAIN.end(NIGHT))) {
                throw new ScraperException(FailureKind.NETWORK, "timeout");
            }
            return PRODUCTS;
        };
        job().dispatch();
        now = RETRY.start(NIGHT);
        job().dispatch();
        runner.runNow(A);
        jdbc.update("UPDATE scrape_run SET requests = 2, response_bytes = 125");
        now = RETRY.end(NIGHT);
        job().dispatch();
        job().dispatch();
        assertThat(jdbc.queryForMap("""
                SELECT planned, succeeded, products::int, attempts::int, requests::int, response_bytes::int
                FROM monitoring.nights WHERE night = ?""", NIGHT))
                .containsEntry("planned", 2).containsEntry("succeeded", 2).containsEntry("products", 2)
                .containsEntry("attempts", 3).containsEntry("requests", 6).containsEntry("response_bytes", 375);
        assertThat(jdbc.queryForList("SELECT trigger_type FROM monitoring.runs", String.class))
                .containsExactlyInAnyOrder("WOLT_NIGHT", "WOLT_NIGHT", "WOLT_NIGHT", "MANUAL");
    }

    @Test
    void cleanupAfterFailedNightHonorsAllDeadlinesAndKeepsCurrentCatalogAndHistory() {
        loader = (code, deadline) -> {
            if (code.equals(B)) {
                throw new ScraperException(FailureKind.NOT_FOUND, "404");
            }
            return PRODUCTS;
        };
        job().dispatch();
        now = RETRY.end(NIGHT);
        job().dispatch();
        jdbc.update("INSERT INTO wolt_access_alert(occurred_at,http_status) VALUES (?,403)",
                MAIN.start(NIGHT).atOffset(ZoneOffset.UTC));
        now = MAIN.start(NIGHT.plusDays(14));
        cleanup.clean();
        assertThat(rows("store_product_snapshot")).isOne();
        now = MAIN.start(NIGHT.plusDays(15));
        cleanup.clean();
        assertThat(rows("store_product_snapshot")).isZero();
        assertThat(rows("scrape_error")).isOne();
        now = MAIN.start(NIGHT.plusDays(31));
        cleanup.clean();
        assertThat(rows("scrape_error")).isZero();
        assertThat(jdbc.queryForMap("SELECT error, failure_kind FROM scrape_run WHERE status = 'FAILED'"))
                .containsEntry("error", null).containsEntry("failure_kind", "NOT_FOUND");
        assertThat(rows("scrape_run")).isEqualTo(2);
        assertThat(rows("wolt_access_alert")).isOne();
        now = MAIN.start(NIGHT.plusDays(91));
        cleanup.clean();
        cleanup.clean();
        for (String table : List.of("scrape_run", "wolt_queue", "wolt_night", "wolt_access_alert")) {
            assertThat(rows(table)).as(table).isZero();
        }
        assertThat(rows("store_product")).isOne();
        assertThat(rows("price_history")).isOne();
    }

    private int rows(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
    }

    @Test
    void criticalThresholdIsStrictAndIncludesUnstartedVenues() {
        jdbc.update("""
                INSERT INTO wolt_night(night, planned, succeeded, failed, unfinished, finished_at)
                VALUES ((now() AT TIME ZONE 'Asia/Nicosia')::date, 10, 9, 0, 1, now())""");
        assertThat(jdbc.queryForMap("SELECT * FROM monitoring.alerts"))
                .containsEntry("incomplete", 0).containsEntry("unfinished", 1).containsEntry("failed", 0);
        jdbc.update("UPDATE wolt_night SET succeeded = 8, failed = 1");
        jdbc.update("UPDATE wolt_source_state SET blocked_status = 403");
        assertThat(jdbc.queryForMap("SELECT * FROM monitoring.alerts"))
                .containsEntry("incomplete", 1).containsEntry("failed", 1).containsEntry("blocked", 1);
    }

    @Test
    void respectsSourcePauseAndPrioritizesFirstRetriesBeforeTheSecondRound() {
        loader = (code, deadline) -> {
            if (calls.size() == 3) {
                now = now.plusSeconds(40);
            }
            throw new ScraperException(FailureKind.SERVER, "503");
        };
        job().dispatch();
        assertThat(calls).containsExactly(A, B);
        now = RETRY.start(NIGHT);
        Instant resume = now.plusSeconds(35);
        jdbc.update("UPDATE wolt_source_state SET retry_at = ?", resume.atOffset(ZoneOffset.UTC));
        assertThat(job().dispatch()).isEqualTo(resume);
        assertThat(calls).containsExactly(A, B);
        now = resume;
        assertThat(job().dispatch()).isEqualTo(now.plusSeconds(60));
        assertThat(calls).containsExactly(A, B, A, B);
        now = now.plusSeconds(60);
        assertThat(job().dispatch()).isEqualTo(now.plusSeconds(120));
        now = now.plusSeconds(120);
        assertThat(job().dispatch()).isEqualTo(RETRY.end(NIGHT));
        assertThat(calls).containsExactly(A, B, A, B, A, B, A, B);
        now = RETRY.end(NIGHT);
        job().dispatch();
        assertSummary(0, 2, 0);
    }

    @Test
    void anAlreadyDueSecondRetryWaitsForEveryVenuesFirstRetry() {
        now = RETRY.start(NIGHT);
        queue.plan(NIGHT, List.of(new WoltPlan(A, now, false), new WoltPlan(B, now, false)));
        for (String code : List.of(A, B)) {
            jdbc.update("""
                    INSERT INTO scrape_run (id, store_id, started_at, finished_at, status, failure_kind,
                                            wolt_night, wolt_attempt, wolt_window)
                    SELECT gen_random_uuid(), id, ?, ?, 'FAILED', 'SERVER', ?, 1, 'MAIN'
                    FROM store WHERE code = ?""", MAIN.start(NIGHT).atOffset(ZoneOffset.UTC),
                    MAIN.end(NIGHT).atOffset(ZoneOffset.UTC), NIGHT, code);
        }
        jdbc.update("""
                INSERT INTO scrape_run (id, store_id, started_at, finished_at, status, failure_kind,
                                        wolt_night, wolt_attempt, wolt_window)
                SELECT gen_random_uuid(), id, ?, ?, 'FAILED', 'SERVER', ?, 2, 'RETRY'
                FROM store WHERE code = ?""", now.atOffset(ZoneOffset.UTC), now.atOffset(ZoneOffset.UTC), NIGHT, A);
        now = now.plusSeconds(120);
        job().dispatch();
        assertThat(calls).containsExactly(B, A);
    }

    @Test
    void appliesAllThreeBackoffsForAStoreFirstStartedAtSix() {
        now = RETRY.start(NIGHT);
        loader = (code, deadline) -> {
            if (code.equals(A)) {
                throw new ScraperException(FailureKind.NETWORK, "Timeout");
            }
            return PRODUCTS;
        };
        for (int delay : List.of(30, 60, 120)) {
            assertThat(job().dispatch()).isEqualTo(now.plusSeconds(delay));
            now = now.plusSeconds(delay);
        }
        assertThat(job().dispatch()).isEqualTo(RETRY.end(NIGHT));
        assertThat(calls).containsExactly(A, B, A, A, A);
    }

    @Test
    void crossingEachDeadlineDiscardsTheDownloadAndCarriesUnfinishedWorkForward() {
        loader = (code, deadline) -> {
            if (code.equals(B)) {
                now = deadline;
            }
            return PRODUCTS;
        };
        job().dispatch();
        assertThat(now).isEqualTo(MAIN.end(NIGHT));
        assertThat(job().dispatch()).isEqualTo(RETRY.start(NIGHT));
        now = RETRY.start(NIGHT);
        job().dispatch();
        assertThat(now).isEqualTo(RETRY.end(NIGHT));
        job().dispatch();
        assertSummary(1, 0, 1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM scrape_run WHERE failure_kind = 'INTERRUPTED'",
                Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM store_product_snapshot", Integer.class)).isOne();
        assertThat(jdbc.queryForObject("SELECT min_order FROM store WHERE code = ?", BigDecimal.class, B)).isNull();
        now = MAIN.start(NIGHT.plusDays(1));
        loader = (code, deadline) -> PRODUCTS;
        job().dispatch();
        assertThat(calls).containsExactly(A, B, B, B, A);
    }

    @Test
    void individualTimeIsExclusiveAndTheWindowLockIsReleasedBeforeWaiting() {
        var settings = new PricingProperties(properties.sync(), Map.of(
                A.toLowerCase(Locale.ROOT), new PricingProperties.StoreSettings(true, "0 15 6 * * *"),
                B.toLowerCase(Locale.ROOT), new PricingProperties.StoreSettings(true, "-")),
                properties.http(), properties.matching());
        var job = new WoltSyncJob(runner, settings, source, queue, locks, clock, statistics);
        assertThat(job.dispatch()).isEqualTo(MAIN.end(NIGHT));
        var lock = locks.lock(new LockConfiguration(Instant.now(), "pricing-wolt-main",
                Duration.ofMinutes(1), Duration.ZERO)).orElseThrow();
        lock.unlock();
        now = RETRY.start(NIGHT);
        assertThat(job.dispatch()).isEqualTo(now.plusSeconds(900));
        assertThat(calls).isEmpty();
        now = now.plusSeconds(900);
        job.dispatch();
        assertThat(calls).containsExactly(A);
    }

    @Test
    void secondInstanceAndManualSyncCannotDuplicateARunningImport() throws Exception {
        var inside = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        loader = (code, deadline) -> {
            inside.countDown();
            try {
                assertThat(release.await(10, TimeUnit.SECONDS)).isTrue();
            } catch (InterruptedException e) {
                throw new IOException(e);
            }
            return PRODUCTS;
        };
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = pool.submit(job()::dispatch);
            try {
                assertThat(inside.await(5, TimeUnit.SECONDS)).isTrue();
                assertThat(job().dispatch()).isEqualTo(now.plusSeconds(10));
                assertThat(runner.runNow(A)).isEmpty();
                assertThat(calls).containsExactly(A);
            } finally {
                release.countDown();
            }
            assertThat(first.get(5, TimeUnit.SECONDS)).isEqualTo(MAIN.end(NIGHT));
        }
        assertThat(calls).containsExactly(A, B);
        now = RETRY.end(NIGHT).plusSeconds(3600);
        loader = (code, deadline) -> {
            assertThat(deadline).isEqualTo(Instant.MAX);
            return PRODUCTS;
        };
        assertThat(runner.runNow(A).orElseThrow().status()).isEqualTo(RunStatus.SUCCESS);
        job().dispatch();
        assertSummary(2, 0, 0);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void manualRunNeverReplacesTheScheduledImport(boolean success) throws Exception {
        var inside = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        loader = (code, deadline) -> {
            if (deadline.equals(Instant.MAX)) {
                inside.countDown();
                try {
                    assertThat(release.await(10, TimeUnit.SECONDS)).isTrue();
                } catch (InterruptedException e) {
                    throw new IOException(e);
                }
                if (!success) {
                    throw new ScraperException(FailureKind.NETWORK, "Timeout");
                }
            }
            return PRODUCTS;
        };
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var manual = pool.submit(() -> runner.runNow(A));
            try {
                assertThat(inside.await(5, TimeUnit.SECONDS)).isTrue();
                now = now.plusSeconds(5);
                assertThat(job().dispatch()).isEqualTo(now.plusSeconds(10));
                assertThat(calls).containsExactly(A, B);
            } finally {
                release.countDown();
            }
            assertThat(manual.get(5, TimeUnit.SECONDS)).isPresent();
        }
        now = now.plusSeconds(10);
        job().dispatch();
        assertThat(calls).containsExactly(A, B, A);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM scrape_run WHERE wolt_night IS NULL", Integer.class))
                .isOne();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM scrape_run WHERE wolt_night = ?", Integer.class, NIGHT))
                .isEqualTo(2);
        now = RETRY.end(NIGHT);
        job().dispatch();
        assertSummary(2, 0, 0);
    }

    private void assertSummary(int succeeded, int failed, int unfinished) {
        assertThat(jdbc.queryForMap("SELECT * FROM wolt_night WHERE night = ?", NIGHT))
                .containsEntry("planned", 2).containsEntry("succeeded", succeeded)
                .containsEntry("failed", failed).containsEntry("unfinished", unfinished);
    }

    private interface Loader {
        List<ScrapedProduct> load(String code, Instant deadline) throws IOException;
    }
}
