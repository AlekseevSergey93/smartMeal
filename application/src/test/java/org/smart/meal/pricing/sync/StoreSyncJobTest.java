package org.smart.meal.pricing.sync;

import org.junit.jupiter.api.Test;
import org.smart.meal.pricing.sync.StoreSyncJob.ScheduledStore;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.scheduling.support.SimpleTriggerContext;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class StoreSyncJobTest {

    private final StoreSyncRunner runner = mock(StoreSyncRunner.class);

    @Test
    void schedulesEnabledStoresWithTheirCron() {
        PricingProperties properties = properties(Map.of(
                "metro", new PricingProperties.StoreSettings(null, "0 30 5 * * *"),
                "sklavenitis_wolt_ypsonas", new PricingProperties.StoreSettings(true, "-")));
        given(runner.enabledStoreCodes()).willReturn(List.of(
                "METRO", "SKLAVENITIS_WOLT_YPSONAS", "SKLAVENITIS_WOLT_KATHOLIKI"));
        given(runner.isWolt("SKLAVENITIS_WOLT_YPSONAS")).willReturn(true);
        given(runner.isWolt("SKLAVENITIS_WOLT_KATHOLIKI")).willReturn(true);
        StoreSyncJob job = new StoreSyncJob(runner, properties, mock(RunStatistics.class));

        assertThat(job.schedule()).containsExactlyInAnyOrder(
                new ScheduledStore("METRO", "0 30 5 * * *"));
    }

    @Test
    void directMetroRunsAtFourInCyprusRegardlessOfTheServerZone() {
        given(runner.enabledStoreCodes()).willReturn(List.of("METRO"));
        var registrar = new ScheduledTaskRegistrar();
        new StoreSyncJob(runner, properties(Map.of()), mock(RunStatistics.class)).configureTasks(registrar);
        var trigger = registrar.getCronTaskList().getFirst().getTrigger();
        var context = new SimpleTriggerContext(Clock.fixed(Instant.parse("2026-07-01T00:00:00Z"), ZoneOffset.UTC));
        assertThat(trigger.nextExecution(context)).isEqualTo("2026-07-01T01:00:00Z");
    }

    @Test
    void scheduledRunUsesTheLockingRunner() {
        StoreSyncJob job = new StoreSyncJob(runner, properties(Map.of()), mock(RunStatistics.class));

        job.run("METRO");

        verify(runner).runScheduled("METRO");
    }

    private static PricingProperties properties(Map<String, PricingProperties.StoreSettings> stores) {
        return new PricingProperties(
                new PricingProperties.Sync("0 0 4 * * *", 0.2, Duration.ofDays(14), Duration.ofHours(2)),
                stores, null, null);
    }
}
