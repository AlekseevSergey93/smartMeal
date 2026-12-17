package org.smart.meal.pricing.sync;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.CronTask;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.scheduling.support.CronTrigger;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Direct stores only (FR-40, NFR-04): one cron task per store with a scraper — the store's own cron
 * from {@code smartmeal.pricing.stores.<code>.cron} or the common {@code smartmeal.pricing.sync.cron}.
 * Each run holds the ShedLock lock of the store ({@link StoreSyncRunner}), shared with manual runs.
 */
@Component
class StoreSyncJob implements SchedulingConfigurer {

    private static final Logger log = LoggerFactory.getLogger(StoreSyncJob.class);

    private final StoreSyncRunner runner;
    private final PricingProperties properties;
    private final RunStatistics statistics;

    StoreSyncJob(StoreSyncRunner runner, PricingProperties properties, RunStatistics statistics) {
        this.statistics = statistics;
        this.runner = runner;
        this.properties = properties;
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        for (ScheduledStore store : schedule()) {
            var trigger = new CronTrigger(store.cron(), WoltWindow.ZONE);
            registrar.addCronTask(new CronTask(() -> run(store.code()), trigger));
            log.info("Store {} is synchronized by cron '{}'", store.code(), store.cron());
        }
    }

    /** Stores to schedule: enabled ones with a scraper and a cron that is not disabled. */
    List<ScheduledStore> schedule() {
        List<ScheduledStore> scheduled = new ArrayList<>();
        for (String code : runner.enabledStoreCodes()) {
            if (runner.isWolt(code)) {
                continue;
            }
            String cron = properties.cron(code);
            if (!PricingProperties.DISABLED.equals(cron)) {
                scheduled.add(new ScheduledStore(code, cron));
            }
        }
        return scheduled;
    }

    void run(String storeCode) {
        try {
            if (runner.runScheduled(storeCode).isEmpty()) {
                log.info("Scheduled sync of store {} skipped: store disabled or lock held", storeCode);
            }
        } catch (RuntimeException e) {
            statistics.schedulerFailure("DIRECT", storeCode, e);
        }
    }

    record ScheduledStore(String code, String cron) {
    }
}
