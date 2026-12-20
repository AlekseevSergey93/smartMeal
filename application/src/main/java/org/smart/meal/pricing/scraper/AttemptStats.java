package org.smart.meal.pricing.scraper;

import io.micrometer.core.instrument.LongTaskTimer;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import lombok.Getter;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

/** Owned by a single synchronous attempt. Never store this on a shared scraper or HTTP client. */
@Getter
public final class AttemptStats {

    public enum Stage { CATALOGUE, HTTP, PARSE, PAGINATION, VALIDATION, COMPLETENESS, FILTER, SNAPSHOT, SANITY, APPLY }

    private final MeterRegistry meters;
    private final String source;
    private final WoltCardAudit.Sample sample;
    private Stage stage = Stage.CATALOGUE;
    private Integer httpError;
    private int requests;
    private long responseBytes;
    private long httpNanos;
    private long delayMs;
    private long pauseMs;
    private Integer categories;
    private int categoriesDone;
    private int pages;
    private int declared;
    private int received;
    private int filtered;
    private int duplicates;
    private int knownMissing;
    private int uniqueSeen;

    public AttemptStats(MeterRegistry meters, boolean wolt) {
        this(meters, wolt, WoltCardAudit.Sample.NONE);
    }

    public AttemptStats(MeterRegistry meters, boolean wolt, WoltCardAudit.Sample sample) {
        this.meters = meters;
        this.source = wolt ? "WOLT" : "DIRECT";
        this.sample = sample;
    }

    /** Standalone parsing without a synchronization run. */
    AttemptStats() {
        this(null, false);
    }

    public void stage(Stage stage) {
        this.stage = stage;
    }

    void categories(int count) {
        categories = count;
    }

    void completedCategory() {
        categoriesDone++;
    }

    void page(int expected, int actual) {
        pages++;
        declared += expected;
        received += actual;
    }

    void missing(int count) {
        knownMissing += count;
    }

    public void products(int unique, int rejected, int repeated) {
        uniqueSeen = unique;
        filtered += rejected;
        duplicates += repeated;
    }

    void delay(Duration time) {
        delayMs += time.toMillis();
        if (meters != null) {
            meters.timer("pricing.delay", "source", source).record(time);
        }
    }

    /** Duration requested by the source, not elapsed work time. */
    void pause(Duration time) {
        pauseMs += time.toMillis();
        if (meters != null) {
            meters.timer("pricing.pause", "source", source).record(time);
        }
    }

    Request request() {
        stage = Stage.HTTP;
        requests++;
        return new Request();
    }

    final class Request implements AutoCloseable {
        private final long start = System.nanoTime();
        private final LongTaskTimer.Sample active = meters == null ? null :
                meters.more().longTaskTimer("pricing.http.active", "source", source).start();
        private String status = "IO";

        void response(int code, int bytes) {
            status = code >= 100 && code <= 599 ? Integer.toString(code) : "OTHER";
            responseBytes += bytes;
            if (code >= 100 && code <= 599 && (code < 200 || code >= 300)) {
                httpError = code;
            }
            if (meters != null) {
                meters.counter("pricing.http.response.bytes", "source", source).increment(bytes);
            }
        }

        @Override
        public void close() {
            long elapsed = System.nanoTime() - start;
            httpNanos += elapsed;
            if (meters != null) {
                active.stop();
                meters.counter("pricing.http.requests", "source", source, "status_code", status).increment();
                Timer.builder("pricing.http.duration").tag("source", source)
                        .publishPercentileHistogram().minimumExpectedValue(Duration.ofMillis(1))
                        .maximumExpectedValue(Duration.ofSeconds(60))
                        .register(meters).record(elapsed, TimeUnit.NANOSECONDS);
            }
        }
    }
}
