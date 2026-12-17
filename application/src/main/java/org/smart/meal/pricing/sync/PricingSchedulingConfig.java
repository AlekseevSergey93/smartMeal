package org.smart.meal.pricing.sync;

import net.javacrumbs.shedlock.core.DefaultLockingTaskExecutor;
import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.core.LockingTaskExecutor;
import net.javacrumbs.shedlock.provider.jdbctemplate.JdbcTemplateLockProvider;
import net.javacrumbs.shedlock.support.KeepAliveLockProvider;
import org.springframework.boot.task.ThreadPoolTaskSchedulerCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

import java.time.Clock;

/** Scheduling of store syncs with ShedLock locks in the {@code shedlock} table (V8, NFR-04). */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
class PricingSchedulingConfig {

    @Bean
    Clock pricingClock() {
        return Clock.systemUTC();
    }

    @Bean
    ThreadPoolTaskSchedulerCustomizer pricingScheduler(Clock clock) {
        // Keep Boot's @Async executor separate. Leave threads free for METRO and lease renewal.
        return scheduler -> {
            scheduler.setClock(clock);
            scheduler.setPoolSize(4);
            scheduler.setRemoveOnCancelPolicy(true);
            scheduler.setThreadNamePrefix("pricing-");
        };
    }

    @Bean
    LockProvider lockProvider(JdbcTemplate jdbc, ThreadPoolTaskScheduler taskScheduler) {
        var provider = new JdbcTemplateLockProvider(JdbcTemplateLockProvider.Configuration.builder()
                .withJdbcTemplate(jdbc)
                .usingDbTime()
                .build());
        return new KeepAliveLockProvider(provider, taskScheduler.getScheduledExecutor());
    }

    @Bean
    LockingTaskExecutor lockingTaskExecutor(LockProvider lockProvider) {
        return new DefaultLockingTaskExecutor(lockProvider);
    }
}
