package org.smart.meal.catalog.importer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.smart.meal.catalog.RecipeSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.locks.ReentrantLock;
import java.util.random.RandomGenerator;

/** Serializes all requests to one source, even when its images live on another host. */
@Component
class SourceHttpClient {
    private static final Logger log = LoggerFactory.getLogger(SourceHttpClient.class);

    private static final Set<Integer> REDIRECTS = Set.of(301, 302, 303, 307, 308);

    private final HttpFetcher transport;
    private final CatalogImportProperties properties;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final Sleeper sleeper;
    private final Map<RecipeSource, Slot> slots = new ConcurrentHashMap<>();

    @Autowired
    SourceHttpClient(HttpFetcher transport, CatalogImportProperties properties, JdbcTemplate jdbc) {
        this(transport, properties, jdbc, Clock.systemUTC(), Thread::sleep);
    }

    SourceHttpClient(HttpFetcher transport, CatalogImportProperties properties, JdbcTemplate jdbc,
                     Clock clock, Sleeper sleeper) {
        this.transport = transport;
        this.properties = properties;
        this.jdbc = jdbc;
        this.clock = clock;
        this.sleeper = sleeper;
    }

    HttpFetcher.Response fetch(RecipeSource source, URI uri) throws IOException {
        return fetch(source, uri, transport, false);
    }

    HttpFetcher.Response fetchImage(RecipeSource source, URI uri, boolean deferOnThrottle) throws IOException {
        return fetch(source, uri, transport::fetchImage, deferOnThrottle);
    }

    private HttpFetcher.Response fetch(RecipeSource source, URI uri, HttpFetcher fetcher, boolean deferOnThrottle)
            throws IOException {
        Slot slot = slots.computeIfAbsent(source, this::restore);
        try {
            slot.lock.lockInterruptibly();
            try {
                return request(source, slot, uri, fetcher, deferOnThrottle);
            } finally {
                slot.lock.unlock();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while waiting for " + source, e);
        }
    }

    private HttpFetcher.Response request(RecipeSource source, Slot slot, URI uri, HttpFetcher fetcher,
                                         boolean deferOnThrottle) throws IOException, InterruptedException {
        int attempts = 0;
        int redirects = 0;
        while (true) {
            Duration wait = Duration.between(clock.instant(), slot.next);
            if (deferOnThrottle && slot.consecutive > 0 && wait.isPositive()) {
                throw new SourceStoppedException(uri, 429);
            }
            if (wait.isPositive()) {
                sleeper.sleep(wait);
            }
            HttpFetcher.Response response;
            try {
                response = fetcher.fetch(uri);
                slot.responses.merge(Integer.toString(response.status()), 1, Integer::sum);
            } catch (IOException e) {
                slot.responses.merge("I/O", 1, Integer::sum);
                if (Thread.currentThread().isInterrupted() || ++attempts >= properties.retry().maxAttempts()) {
                    throw e;
                }
                backoff(attempts);
                continue;
            } finally {
                slot.next = clock.instant().plusMillis(delayMillis(properties.requestDelay(), ThreadLocalRandom.current()));
            }

            int status = response.status();
            if (status == 429) {
                pause(source, slot, response.retryAfter());
                if (deferOnThrottle || slot.consecutive >= 3) {
                    throw new SourceStoppedException(uri, status);
                }
                continue;
            }
            if (slot.consecutive > 0) {
                jdbc.update("DELETE FROM catalog_source_pause WHERE source = ?", source.name());
                slot.consecutive = 0;
            }
            if (status == 401 || status == 402 || status == 403) {
                throw new SourceStoppedException(uri, status);
            }
            if (status >= 500 && status < 600 && ++attempts < properties.retry().maxAttempts()) {
                backoff(attempts);
                continue;
            }
            if (response.location() != null && REDIRECTS.contains(status)) {
                if (++redirects > 5) {
                    throw new IOException("Too many redirects for " + source);
                }
                uri = uri.resolve(response.location());
                continue;
            }
            return response;
        }
    }

    private void backoff(int attempts) throws InterruptedException {
        sleeper.sleep(Duration.ofSeconds(1L << Math.min(6, attempts - 1)));
    }

    static long delayMillis(CatalogImportProperties.RequestDelay delay, RandomGenerator random) {
        return random.nextLong(delay.min().toMillis(), delay.max().toMillis() + 1)
                + random.nextLong(delay.jitter().toMillis() + 1);
    }

    private void pause(RecipeSource source, Slot slot, String header) {
        slot.consecutive++;
        Duration fallback = properties.retry().initialBackoff().multipliedBy(slot.consecutive == 1 ? 1 : 4);
        Instant until = retryAt(header, clock.instant(), fallback);
        if (until.isAfter(slot.next)) {
            slot.next = until;
        }
        jdbc.update("""
                INSERT INTO catalog_source_pause(source, retry_at, consecutive_429) VALUES (?, ?, ?)
                ON CONFLICT (source) DO UPDATE SET retry_at = excluded.retry_at,
                    consecutive_429 = excluded.consecutive_429
                """, source.name(), slot.next.atOffset(ZoneOffset.UTC), slot.consecutive);
        log.warn("{} HTTP 429 #{}: no requests until {}", source, slot.consecutive, slot.next);
    }

    static Instant retryAt(String header, Instant now, Duration fallback) {
        if (header != null) {
            try {
                String value = header.strip();
                if (value.matches("[0-9]+")) {
                    return now.plusSeconds(Long.parseLong(value));
                }
                return ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
            } catch (NumberFormatException | DateTimeException | ArithmeticException ignored) {
                // Invalid Retry-After. Apply the configured cooldown.
            }
        }
        return now.plus(fallback);
    }

    private Slot restore(RecipeSource source) {
        Slot slot = new Slot();
        jdbc.query("SELECT retry_at, consecutive_429 FROM catalog_source_pause WHERE source = ?", rs -> {
            slot.next = rs.getObject(1, OffsetDateTime.class).toInstant();
            slot.consecutive = rs.getInt(2);
            log.info("{}: restored cooldown until {}", source, slot.next);
        }, source.name());
        return slot;
    }

    Map<String, Integer> responseCounts(RecipeSource source) {
        Slot slot = slots.get(source);
        return slot == null ? Map.of() : Map.copyOf(slot.responses);
    }

    private static final class Slot {
        final Map<String, Integer> responses = new ConcurrentHashMap<>();
        final ReentrantLock lock = new ReentrantLock();
        Instant next = Instant.EPOCH;
        int consecutive;
    }

    interface Sleeper {
        void sleep(Duration duration) throws InterruptedException;
    }
}
