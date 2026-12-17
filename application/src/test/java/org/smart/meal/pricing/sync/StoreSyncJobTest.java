package org.smart.meal.pricing.sync;

import org.junit.jupiter.api.Test;
import org.smart.meal.pricing.sync.StoreSyncJob.ScheduledStore;

import java.time.Duration;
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
        StoreSyncJob job = new StoreSyncJob(runner, properties);

        assertThat(job.schedule()).containsExactlyInAnyOrder(
                new ScheduledStore("METRO", "0 30 5 * * *"),
                new ScheduledStore("SKLAVENITIS_WOLT_KATHOLIKI", "0 0 4 * * *"));
    }

    @Test
    void scheduledRunUsesTheLockingRunner() {
        StoreSyncJob job = new StoreSyncJob(runner, properties(Map.of()));

        job.run("METRO");

        verify(runner).runScheduled("METRO");
    }

    private static PricingProperties properties(Map<String, PricingProperties.StoreSettings> stores) {
        return new PricingProperties(
                new PricingProperties.Sync("0 0 4 * * *", 0.2, Duration.ofDays(14), Duration.ofHours(2)),
                stores, null, null);
    }
}
