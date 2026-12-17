package org.smart.meal.catalog.importer;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.smart.meal.catalog.RecipeSource.ALLRECIPES;
import static org.smart.meal.catalog.RecipeSource.EDA_RU;

class SourceHttpClientTest {
    private static final URI PAGE = URI.create("https://eda.rambler.ru/recepty/supy/test-1");
    private static final URI COVER = URI.create("https://img02.rl0.ru/cover.jpg");
    private static final Instant NOW = Instant.parse("2026-01-01T10:00:00Z");
    private static final Duration FALLBACK = Duration.ofMinutes(15);
    private final List<Duration> waits = new ArrayList<>();

    private SourceHttpClient client(HttpFetcher transport) {
        var settings = new CatalogImportProperties(List.of(), List.of(EDA_RU, ALLRECIPES), 1,
                "test", null, Duration.ofSeconds(1), null, new CatalogImportProperties.Retry(3, FALLBACK),
                Duration.ofSeconds(30), "test", 0, new CatalogImportProperties.Images(true, false));
        return new SourceHttpClient(transport, settings, mock(JdbcTemplate.class),
                Clock.fixed(NOW, ZoneOffset.UTC), waits::add);
    }

    private static HttpFetcher.Response status(int code) {
        return new HttpFetcher.Response(code, new byte[0], null);
    }

    @Test
    void jitterIsAppliedOnEveryInterval() {
        var delay = new CatalogImportProperties.RequestDelay(Duration.ofSeconds(1), Duration.ofSeconds(3),
                Duration.ofMillis(500));
        Random random = new Random(17);
        var values = java.util.stream.LongStream.range(0, 10000)
                .map(n -> SourceHttpClient.delayMillis(delay, random)).summaryStatistics();
        assertThat(values.getMin()).isBetween(1000L, 1100L);
        assertThat(values.getMax()).isBetween(3400L, 3500L);
        assertThat(values.getAverage()).isBetween(2200.0, 2300.0);
    }

    @Test
    void throttlesRedirectAndImageAcrossHostsWithoutDelayingAnotherSource() throws IOException {
        SourceHttpClient client = client(uri -> uri.equals(PAGE)
                ? new HttpFetcher.Response(302, new byte[0], null, null, "/redirected") : status(200));
        client.fetch(EDA_RU, PAGE);
        client.fetch(ALLRECIPES, URI.create("https://www.allrecipes.com/sitemap.xml"));
        client.fetch(EDA_RU, COVER);
        assertThat(waits).containsExactly(Duration.ofSeconds(1), Duration.ofSeconds(1));
    }

    @Test
    void usesSecondsDatesAndFallbackForRetryAfter() {
        assertThat(SourceHttpClient.retryAt("120", NOW, FALLBACK)).isEqualTo(NOW.plusSeconds(120));
        assertThat(SourceHttpClient.retryAt("Thu, 01 Jan 2026 10:03:00 GMT", NOW, FALLBACK))
                .isEqualTo(NOW.plusSeconds(180));
        assertThat(SourceHttpClient.retryAt("-1", NOW, FALLBACK)).isEqualTo(NOW.plus(FALLBACK));
        assertThat(SourceHttpClient.retryAt(null, NOW, FALLBACK)).isEqualTo(NOW.plus(FALLBACK));
    }

    @Test
    void backsOffAndStopsAfterThreeConsecutiveLimits() {
        var calls = new AtomicInteger();
        SourceHttpClient client = client(uri -> {
            calls.incrementAndGet();
            return status(429);
        });
        assertThatThrownBy(() -> client.fetch(EDA_RU, PAGE))
                .isInstanceOf(SourceStoppedException.class).hasMessageContaining("429");
        assertThat(calls.get()).isEqualTo(3);
        assertThat(waits).containsExactly(Duration.ofMinutes(15), Duration.ofHours(1));
    }

    @Test
    void stopsOnDeniedAccessWithoutRetry() {
        for (int code : List.of(401, 402, 403)) {
            SourceHttpClient client = client(uri -> status(code));
            assertThatThrownBy(() -> client.fetch(ALLRECIPES, PAGE))
                    .isInstanceOf(SourceStoppedException.class).hasMessageContaining(String.valueOf(code));
        }
        assertThat(waits).isEmpty();
    }

    @Test
    void retriesTransientErrorsButNotGonePages() throws IOException {
        var calls = new AtomicInteger();
        SourceHttpClient client = client(uri -> switch (calls.incrementAndGet()) {
            case 1 -> throw new java.net.http.HttpTimeoutException("timeout");
            case 2 -> status(503);
            default -> status(410);
        });
        assertThat(client.fetch(EDA_RU, PAGE).status()).isEqualTo(410);
        assertThat(calls.get()).isEqualTo(3);
        assertThat(waits).contains(Duration.ofSeconds(1), Duration.ofSeconds(2));
    }

    @Test
    void rejectsHtmlAndInvalidImages() {
        assertThatThrownBy(() -> RecipeImageDownloader.extension("<html>login</html>".getBytes()))
                .isInstanceOf(IOException.class);
        assertThatThrownBy(() -> RecipeImageDownloader.extension(new byte[] {(byte) 0xff, (byte) 0xd8, 0}))
                .isInstanceOf(IOException.class);
        assertThat(EdaRuParser.isPlaceholder("https://img02.rl0.ru/special/no_img.jpg?size=1")).isTrue();
    }
}
