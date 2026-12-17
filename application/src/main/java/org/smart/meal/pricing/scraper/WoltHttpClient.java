package org.smart.meal.pricing.scraper;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.smart.meal.pricing.domain.FailureKind;
import org.smart.meal.pricing.scraper.WoltSource.State;
import org.smart.meal.pricing.sync.WoltWindow;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.net.URI;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ThreadLocalRandom;
import java.util.random.RandomGenerator;

@Component
class WoltHttpClient {

    private static final Logger log = LoggerFactory.getLogger(WoltHttpClient.class);
    private final WoltTransport transport;
    private final WoltSource source;
    private final TransactionTemplate transactions;
    private final Clock clock;
    private final Sleeper sleeper;
    private final RandomGenerator random;

    @Autowired
    WoltHttpClient(WoltTransport transport, WoltSource source, PlatformTransactionManager manager, Clock clock) {
        this(transport, source, manager, clock, Thread::sleep, ThreadLocalRandom.current());
    }

    WoltHttpClient(WoltTransport transport, WoltSource source, PlatformTransactionManager manager, Clock clock,
                   Sleeper sleeper, RandomGenerator random) {
        this.transport = transport;
        this.source = source;
        this.transactions = new TransactionTemplate(manager);
        transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.clock = clock;
        this.sleeper = sleeper;
        this.random = random;
    }

    String get(URI uri, Instant deadline) throws ScraperException {
        return get(uri, deadline, new AttemptStats());
    }

    String get(URI uri, Instant deadline, AttemptStats stats) throws ScraperException {
        while (!Thread.currentThread().isInterrupted()) {
            checkDeadline(deadline);
            // Commit the cooldown and release the lock before throwing an HTTP error or sleeping.
            Exchange result = transactions.execute(tx -> source.tryLock()
                    .map(state -> request(uri, state, deadline, stats)).orElseGet(() -> Exchange.waitFor(Duration.ofMillis(100))));
            checkDeadline(deadline);
            if (result.failure != null) {
                if (result.failure.kind() == FailureKind.INTERRUPTED) {
                    Thread.currentThread().interrupt();
                }
                throw result.failure;
            }
            if (result.delay == null) {
                return result.body;
            }
            try {
                Duration delay = bounded(result.delay, deadline);
                sleeper.sleep(delay);
                stats.delay(delay);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        throw new ScraperException(FailureKind.INTERRUPTED, "Wolt request interrupted");
    }

    private void checkDeadline(Instant deadline) throws ScraperException {
        if (!clock.instant().isBefore(deadline)) {
            throw new ScraperException(FailureKind.INTERRUPTED, "Wolt window ended");
        }
    }

    private Duration bounded(Duration duration, Instant deadline) {
        Duration remaining = Duration.between(clock.instant(), deadline);
        return remaining.compareTo(duration) < 0 ? remaining : duration;
    }

    private Exchange request(URI uri, State state, Instant deadline, AttemptStats stats) {
        stats.stage(AttemptStats.Stage.HTTP);
        Instant now = clock.instant();
        if (state.blockedStatus() != null) {
            return Exchange.failed(FailureKind.ACCESS_DENIED, "Wolt blocked after HTTP " + state.blockedStatus());
        }
        if (now.isBefore(state.pausedUntil())) {
            return Exchange.failed(FailureKind.RATE_LIMIT, "Wolt paused until " + state.pausedUntil());
        }
        if (now.isBefore(state.nextRequestAt())) {
            return Exchange.waitFor(Duration.between(now, state.nextRequestAt()));
        }
        WoltTransport.Response response;
        try {
            Duration timeout = bounded(WoltTransport.TIMEOUT, deadline);
            if (!timeout.isPositive() || Thread.currentThread().isInterrupted()) {
                return Exchange.failed(FailureKind.INTERRUPTED, "Wolt request cancelled");
            }
            try (var request = stats.request()) {
                response = transport.fetch(uri, timeout);
                request.response(response.status(), response.bytes());
            }
        } catch (InterruptedException e) {
            return Exchange.failed(FailureKind.INTERRUPTED, "Wolt request interrupted");
        } catch (IOException e) {
            return Exchange.failed(FailureKind.NETWORK, "Wolt network error: " + e.getClass().getSimpleName());
        }

        Instant received = clock.instant();
        Instant next = received.plusMillis(delayMillis(random));
        int status = response.status();
        if (status == 429) {
            int count = state.consecutive429() + 1;
            Instant retry = retryAt(response.retryAfter(), received, count);
            Instant stop = count < 3 ? Instant.EPOCH : WoltWindow.at(received)
                    .map(window -> window.end(received.atZone(WoltWindow.ZONE).toLocalDate())).orElse(Instant.EPOCH);
            State paused = new State(next, retry, count, stop, null);
            source.save(paused, received);
            stats.pause(Duration.between(received, paused.pausedUntil()));
            log.warn("Wolt HTTP 429 #{}: no requests until {}", count, paused.pausedUntil());
            return Exchange.failed(FailureKind.RATE_LIMIT, "Wolt HTTP 429, paused until " + paused.pausedUntil());
        }
        boolean denied = status == 401 || status == 403;
        source.save(new State(next, Instant.EPOCH, 0, Instant.EPOCH, denied ? status : null), received);
        if (denied) {
            log.error("Wolt HTTP {}: all venues blocked until administrative intervention", status);
            return Exchange.failed(FailureKind.ACCESS_DENIED, "Wolt HTTP " + status);
        }
        if (status == 404) {
            return Exchange.failed(FailureKind.NOT_FOUND, "Wolt HTTP 404, check venue or category slug");
        }
        if (status < 200 || status >= 300) {
            return Exchange.failed(status >= 500 ? FailureKind.SERVER : FailureKind.HTTP, "Wolt HTTP " + status);
        }
        return new Exchange(response.body(), null, null);
    }

    static long delayMillis(RandomGenerator random) {
        return random.nextLong(1000, 2001) + (random.nextInt(5) == 0 ? random.nextLong(501) : 0);
    }

    static Instant retryAt(String header, Instant now, int count) {
        if (header != null) {
            try {
                String value = header.strip();
                if (value.matches("[0-9]+")) {
                    Instant retry = now.plusSeconds(Long.parseLong(value));
                    // Leave out impossible dates, including values overflowing a PostgreSQL timestamp.
                    if (retry.atZone(WoltWindow.ZONE).getYear() < 294276) {
                        return retry;
                    }
                } else {
                    Instant date = ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
                    if (date.isAfter(now)) {
                        return date;
                    }
                }
            } catch (DateTimeException | NumberFormatException | ArithmeticException ignored) {
                // Invalid header, use the escalating fallback.
            }
        }
        return now.plus(Duration.ofMinutes(count == 1 ? 15 : 60));
    }

    private record Exchange(String body, ScraperException failure, Duration delay) {
        static Exchange failed(FailureKind kind, String message) {
            return new Exchange(null, new ScraperException(kind, message), null);
        }

        static Exchange waitFor(Duration delay) {
            return new Exchange(null, null, delay);
        }
    }

    interface Sleeper {
        void sleep(Duration delay) throws InterruptedException;
    }
}
