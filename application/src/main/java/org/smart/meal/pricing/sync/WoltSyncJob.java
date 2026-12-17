package org.smart.meal.pricing.sync;

import net.javacrumbs.shedlock.core.LockConfiguration;
import net.javacrumbs.shedlock.core.LockProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.smart.meal.pricing.scraper.WoltSource;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

/** One sequential dispatcher. Only the next wake-up is local, all decisions can be rebuilt after a restart. */
@Component
@ConditionalOnProperty(name = "smartmeal.pricing.wolt-scheduling-enabled", matchIfMissing = true)
class WoltSyncJob implements SchedulingConfigurer {

    private static final Logger log = LoggerFactory.getLogger(WoltSyncJob.class);
    private static final Duration RECHECK = Duration.ofSeconds(10);

    private final StoreSyncRunner runner;
    private final PricingProperties properties;
    private final WoltSource source;
    private final WoltQueue queue;
    private final LockProvider locks;
    private final Clock clock;
    private volatile Instant nextWakeUp;

    WoltSyncJob(StoreSyncRunner runner, PricingProperties properties, WoltSource source, WoltQueue queue,
                LockProvider locks, Clock clock) {
        this.runner = runner;
        this.properties = properties;
        this.source = source;
        this.queue = queue;
        this.locks = locks;
        this.clock = clock;
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        registrar.addTriggerTask(() -> {
            try {
                nextWakeUp = dispatch();
            } catch (RuntimeException e) {
                log.error("Wolt queue failed, will resume from PostgreSQL", e);
                nextWakeUp = clock.instant().plus(RECHECK);
            }
        }, context -> nextWakeUp == null ? clock.instant() : nextWakeUp);
    }

    Instant dispatch() {
        Instant now = clock.instant();
        LocalDate night = now.atZone(WoltWindow.ZONE).toLocalDate();
        queue.finishThrough(night.minusDays(1), now);
        if (!now.isBefore(WoltWindow.RETRY.end(night))) {
            return withLock(WoltWindow.RETRY, now, () -> {
                queue.finishThrough(night, clock.instant());
                return WoltWindow.MAIN.start(night.plusDays(1));
            });
        }
        var active = WoltWindow.at(now);
        if (active.isEmpty()) {
            return WoltWindow.RETRY.start(night);
        }
        var window = active.get();
        Instant end = window.end(night);
        return earlier(end, withLock(window, now, () -> {
            if (!clock.instant().isBefore(end)) {
                return end;
            }
            queue.plan(night, plan(night));
            queue.recover(night, clock.instant());
            return drain(night, window, end);
        }));
    }

    private Instant withLock(WoltWindow window, Instant now, Supplier<Instant> task) {
        String name = "pricing-wolt-" + window.name().toLowerCase(Locale.ROOT);
        var lock = locks.lock(new LockConfiguration(now, name, StoreSyncRunner.WOLT_LEASE, Duration.ZERO));
        if (lock.isEmpty()) {
            return now.plus(RECHECK);
        }
        try {
            return task.get();
        } finally {
            lock.get().unlock();
        }
    }

    private List<WoltPlan> plan(LocalDate night) {
        List<WoltPlan> plan = new ArrayList<>();
        for (String code : runner.enabledStoreCodes()) {
            if (runner.isWolt(code)) {
                try {
                    WoltPlan.forNight(code, night, properties.ownCron(code)).ifPresent(plan::add);
                } catch (IllegalArgumentException e) {
                    log.error("Invalid Wolt cron for {}, skipping this venue", code, e);
                }
            }
        }
        return plan;
    }

    /** Drain ready entries under the shared lock. Release it before waiting for a cron, cooldown or retry. */
    private Instant drain(LocalDate night, WoltWindow window, Instant end) {
        var busy = new HashSet<String>();
        while (clock.instant().isBefore(end) && !Thread.currentThread().isInterrupted()) {
            var state = source.state();
            Instant now = clock.instant();
            if (state.blockedStatus() != null) {
                return now.plusSeconds(60);
            }
            if (state.pausedUntil().isAfter(now)) {
                return state.pausedUntil();
            }
            Instant wake = busy.isEmpty() ? end : earlier(end, now.plus(RECHECK));
            WoltQueueItem ready = null;
            for (var item : queue.items(night)) {
                if (busy.contains(item.code())) {
                    continue;
                }
                Instant due = item.nextAt(window);
                if (due.isAfter(now)) {
                    wake = earlier(wake, due);
                } else if (ready == null || WoltQueueItem.ORDER.compare(item, ready) < 0) {
                    ready = item;
                }
            }
            if (ready == null) {
                return wake;
            }
            if (!clock.instant().isBefore(end)) {
                return end;
            }
            var attempt = new WoltAttempt(night, window, ready.attempts() + 1);
            try {
                if (runner.runNight(ready.code(), attempt).isEmpty()) {
                    busy.add(ready.code());
                }
            } catch (RuntimeException e) {
                log.error("Wolt queue could not process {} on attempt {}", ready.code(), attempt.number(), e);
                busy.add(ready.code());
            }
        }
        return end;
    }

    private static Instant earlier(Instant first, Instant second) {
        return first.isBefore(second) ? first : second;
    }
}
