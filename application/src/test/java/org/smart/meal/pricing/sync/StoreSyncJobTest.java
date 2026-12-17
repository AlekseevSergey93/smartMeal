package org.smart.meal.pricing.sync;

import org.junit.jupiter.api.Test;
import org.smart.meal.pricing.scraper.ScrapedProduct;
import org.smart.meal.pricing.scraper.StoreScraper;
import org.smart.meal.pricing.sync.StoreSyncJob.ScheduledStore;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class StoreSyncJobTest {

    private final StoreSyncRunner runner = mock(StoreSyncRunner.class);

    @Test
    void schedulesEnabledStoresWithTheirCron() {
        PricingProperties properties = properties(Map.of(
                "metro", new PricingProperties.StoreSettings(null, "0 30 5 * * *"),
                "lidl", new PricingProperties.StoreSettings(false, null),
                "sklavenitis_wolt_ypsonas", new PricingProperties.StoreSettings(true, "-")));
        StoreSyncJob job = new StoreSyncJob(List.of(scraper("METRO"), scraper("LIDL"),
                scraper("SKLAVENITIS_WOLT_YPSONAS"), scraper("SKLAVENITIS_WOLT_KATHOLIKI")), runner, properties);

        assertThat(job.schedule()).containsExactlyInAnyOrder(
                new ScheduledStore("METRO", "0 30 5 * * *"),
                new ScheduledStore("SKLAVENITIS_WOLT_KATHOLIKI", "0 0 4 * * *"));
    }

    @Test
    void scheduledRunUsesTheLockingRunner() {
        StoreSyncJob job = new StoreSyncJob(List.of(scraper("METRO")), runner, properties(Map.of()));

        job.run("METRO");

        verify(runner).runScheduled("METRO");
    }

    private static PricingProperties properties(Map<String, PricingProperties.StoreSettings> stores) {
        return new PricingProperties(
                new PricingProperties.Sync("0 0 4 * * *", 0.2, Duration.ofDays(14), Duration.ofHours(2)),
                stores, null, null);
    }

    private static StoreScraper scraper(String code) {
        return new StoreScraper() {
            @Override
            public String storeCode() {
                return code;
            }

            @Override
            public List<ScrapedProduct> scrape() {
                return List.of();
            }
        };
    }
}
