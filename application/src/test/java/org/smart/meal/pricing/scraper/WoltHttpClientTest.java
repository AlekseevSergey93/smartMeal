package org.smart.meal.pricing.scraper;

import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.smart.meal.TestcontainersConfiguration;
import org.smart.meal.pricing.domain.FailureKind;
import org.smart.meal.pricing.scraper.WoltTransport.Response;
import org.smart.meal.pricing.sync.WoltWindow;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import java.io.IOException;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.random.RandomGenerator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class WoltHttpClientTest {

    private static final URI HOME = URI.create("https://wolt.com/test");
    private static final URI API = URI.create("https://consumer-api.wolt.com/test");
    private static final Response OK = new Response(200, null, "ok");
    private static final Instant START = WoltWindow.MAIN.start(LocalDate.of(2026, 12, 17));
    @Autowired private WoltSource source;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PlatformTransactionManager manager;
    private final WoltTransport transport = mock(WoltTransport.class);
    private final RandomGenerator random = mock(RandomGenerator.class);
    private final Clock clock = mock(Clock.class);
    private volatile Instant now = START;

    @AfterEach
    void resetState() {
        jdbc.update("DELETE FROM wolt_access_alert");
        jdbc.update("""
                UPDATE wolt_source_state SET blocked_status = NULL, next_request_at = 'epoch',
                    retry_at = 'epoch', stopped_until = 'epoch', consecutive_429 = 0""");
    }

    private WoltHttpClient client() {
        when(clock.instant()).thenAnswer(call -> now);
        return new WoltHttpClient(transport, source, manager, clock, delay -> now = now.plus(delay), random);
    }

    @ParameterizedTest
    @CsvSource({"1000,1,0,1000", "2000,4,0,2000", "1000,0,0,1000", "2000,0,500,2500"})
    void enforcesDelayAcrossHostsAndRestarts(long base, int draw, long extra, long expected) throws Exception {
        when(random.nextLong(1000, 2001)).thenReturn(base);
        when(random.nextInt(5)).thenReturn(draw);
        when(random.nextLong(501)).thenReturn(extra);
        when(transport.fetch(any(), eq(Duration.ofSeconds(60)))).thenReturn(OK);

        assertThat(client().get(HOME, Instant.MAX)).isEqualTo("ok");
        assertThat(client().get(API, Instant.MAX)).isEqualTo("ok");
        assertThat(now).isEqualTo(START.plusMillis(expected));
        verify(random, times(draw == 0 ? 2 : 0)).nextLong(501);
    }

    @Test
    void exportsOnlyBoundedHttpSeriesAndCountsErrorBodiesInBytes() throws Exception {
        var registry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        try {
            var stats = new AttemptStats(registry, true);
            when(random.nextLong(1000, 2001)).thenReturn(1000L);
            when(transport.fetch(any(), any())).thenReturn(OK, new Response(429, "10", "€"));
            client().get(HOME, Instant.MAX, stats);
            assertThatThrownBy(() -> client().get(API, Instant.MAX, stats)).isInstanceOf(ScraperException.class);
            assertThat(stats.getRequests()).isEqualTo(2);
            assertThat(stats.getResponseBytes()).isEqualTo(5);
            assertThat(stats.getHttpError()).isEqualTo(429);
            assertThat(stats.getPauseMs()).isEqualTo(10000);
            assertThat(stats.getDelayMs()).isEqualTo(1000);
            registry.getMeters().forEach(m -> {
                assertThat(m.getId().getTag("source")).isEqualTo("WOLT");
                assertThat(m.getId().getTags()).allMatch(t -> t.getKey().equals("source")
                        || t.getKey().equals("status_code") && t.getValue().matches("200|429"));
            });
            assertThat(registry.scrape()).contains("pricing_http_duration_seconds_bucket",
                    "pricing_http_response_bytes_total", "pricing_http_requests_total",
                    "pricing_http_active_seconds_count", "pricing_delay_seconds_sum", "pricing_pause_seconds_sum")
                    .doesNotContain("wolt.com", "€");
        } finally {
            registry.close();
        }
    }

    @Test
    void twoClientsCannotFetchSimultaneously() throws Exception {
        var inside = new AtomicInteger();
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var contended = new CountDownLatch(1);
        when(transport.fetch(any(), any())).thenAnswer(call -> {
            assertThat(inside.incrementAndGet()).isOne();
            entered.countDown();
            assertThat(release.await(5, TimeUnit.SECONDS)).isTrue();
            inside.decrementAndGet();
            return OK;
        });
        var first = client();
        var other = new WoltHttpClient(transport, source, manager, clock, delay -> {
            contended.countDown();
            Thread.sleep(10);
        }, random);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var a = pool.submit(() -> first.get(HOME, Instant.MAX));
            assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
            var b = pool.submit(() -> other.get(API, Instant.MAX));
            try {
                assertThat(contended.await(5, TimeUnit.SECONDS)).isTrue();
                verify(transport, times(1)).fetch(any(), any());
            } finally {
                release.countDown();
            }
            assertThat(a.get(5, TimeUnit.SECONDS)).isEqualTo("ok");
            assertThat(b.get(5, TimeUnit.SECONDS)).isEqualTo("ok");
        }
    }

    @Test
    void persistsEscalatingPausesAndStopsTheCurrentWindowAtTheThird429() throws Exception {
        when(transport.fetch(any(), any())).thenReturn(new Response(429, null, ""),
                new Response(429, "bad", ""), new Response(429, "25", ""), OK);
        expectFailure(HOME, FailureKind.RATE_LIMIT);
        assertThat(source.state().retryAt()).isEqualTo(now.plusSeconds(900));
        expectFailure(API, FailureKind.RATE_LIMIT);
        verify(transport, times(1)).fetch(any(), any());
        now = source.state().retryAt();
        expectFailure(API, FailureKind.RATE_LIMIT);
        assertThat(source.state().retryAt()).isEqualTo(now.plusSeconds(3600));
        now = source.state().retryAt();
        expectFailure(HOME, FailureKind.RATE_LIMIT);
        assertThat(source.state().retryAt()).isEqualTo(now.plusSeconds(25));
        assertThat(source.state().consecutive429()).isEqualTo(3);
        assertThat(source.state().stoppedUntil()).isEqualTo(START.plus(Duration.ofHours(5)));
        now = now.plusSeconds(30);
        expectFailure(API, FailureKind.RATE_LIMIT);
        verify(transport, times(3)).fetch(any(), any());
        now = source.state().stoppedUntil();
        assertThat(client().get(API, Instant.MAX)).isEqualTo("ok");
        assertThat(source.state().consecutive429()).isZero();
    }

    @Test
    void acceptsHttpDatesAndFallsBackForInvalidHeaders() {
        Instant base = Instant.parse("2026-01-01T00:00:00Z");
        assertThat(WoltHttpClient.retryAt("Thu, 1 Jan 2026 00:01:00 GMT", base, 1)).isEqualTo(base.plusSeconds(60));
        assertThat(WoltHttpClient.retryAt("-2", base, 1)).isEqualTo(base.plusSeconds(900));
        assertThat(WoltHttpClient.retryAt("999999999999999999999", base, 2)).isEqualTo(base.plusSeconds(3600));
    }

    @ParameterizedTest
    @CsvSource({"401", "403"})
    void accessDenialBlocksAllHostsUntilAnAdministratorClearsIt(int status) throws Exception {
        when(transport.fetch(any(), any())).thenReturn(new Response(status, null, "private"), OK);
        expectFailure(HOME, FailureKind.ACCESS_DENIED);
        now = now.plus(Duration.ofDays(3));
        expectFailure(API, FailureKind.ACCESS_DENIED);
        verify(transport, times(1)).fetch(any(), any());
        assertThat(jdbc.queryForList("SELECT http_status FROM wolt_access_alert", Integer.class)).containsExactly(status);
        jdbc.update("UPDATE wolt_source_state SET blocked_status = NULL WHERE id = 1");
        assertThat(client().get(API, Instant.MAX)).isEqualTo("ok");
    }

    @Test
    void networkAndServerErrorsAreRetryableAnd404IsLocalToTheVenue() throws Exception {
        when(transport.fetch(any(), any())).thenThrow(new IOException("private"))
                .thenReturn(new Response(503, null, ""), new Response(404, null, ""), OK);
        expectFailure(API, FailureKind.NETWORK);
        expectFailure(API, FailureKind.SERVER);
        expectFailure(HOME, FailureKind.NOT_FOUND);
        assertThat(FailureKind.NETWORK.retryable()).isTrue();
        assertThat(FailureKind.SERVER.retryable()).isTrue();
        assertThat(FailureKind.NOT_FOUND.retryable()).isFalse();
        assertThat(client().get(API, Instant.MAX)).isEqualTo("ok");
    }

    @ParameterizedTest
    @CsvSource({"MAIN", "RETRY"})
    void stopsTheInterRequestDelayAtTheDeadlineButAllowsManualRuns(WoltWindow window) throws Exception {
        var end = window.end(LocalDate.of(2026, 12, 17));
        now = end.minusMillis(100);
        when(random.nextLong(1000, 2001)).thenReturn(2000L);
        when(transport.fetch(any(), any())).thenReturn(OK);
        var http = client();
        assertThat(http.get(HOME, end)).isEqualTo("ok");
        assertThatThrownBy(() -> http.get(API, end)).isInstanceOfSatisfying(ScraperException.class,
                failure -> assertThat(failure.kind()).isEqualTo(FailureKind.INTERRUPTED));
        assertThat(now).isEqualTo(end);
        verify(transport, times(1)).fetch(any(), any());
        assertThat(http.get(HOME, Instant.MAX)).isEqualTo("ok");
        assertThat(now).isEqualTo(end.plusMillis(1900));
    }

    @ParameterizedTest
    @CsvSource({"MAIN", "RETRY"})
    void capsAnActiveRequestAndDiscardsResponsesAtTheBoundary(WoltWindow window) throws Exception {
        var end = window.end(LocalDate.of(2026, 12, 17));
        now = end.minusSeconds(2);
        when(transport.fetch(HOME, Duration.ofSeconds(2))).thenAnswer(call -> {
            now = end;
            return OK;
        });
        var http = client();
        assertThatThrownBy(() -> http.get(HOME, end)).isInstanceOfSatisfying(ScraperException.class,
                failure -> assertThat(failure.kind()).isEqualTo(FailureKind.INTERRUPTED));
        assertThatThrownBy(() -> http.get(API, end)).isInstanceOf(ScraperException.class);
        verify(transport, times(1)).fetch(any(), any());
    }

    private void expectFailure(URI uri, FailureKind kind) {
        assertThatThrownBy(() -> client().get(uri, Instant.MAX)).isInstanceOfSatisfying(ScraperException.class,
                failure -> assertThat(failure.kind()).isEqualTo(kind)).hasMessageNotContaining("private");
    }
}
