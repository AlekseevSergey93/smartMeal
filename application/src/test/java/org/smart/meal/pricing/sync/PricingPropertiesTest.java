package org.smart.meal.pricing.sync;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PricingPropertiesTest {

    private final PricingProperties properties = new PricingProperties(
            new PricingProperties.Sync("0 0 4 * * *", 0.2, Duration.ofDays(14), Duration.ofHours(2)),
            Map.of("metro", new PricingProperties.StoreSettings(true, "0 30 5 * * *"),
                    "sklavenitis_wolt_katholiki", new PricingProperties.StoreSettings(null, null),
                    "lidl", new PricingProperties.StoreSettings(false, null)),
            null, new PricingProperties.Matching(0.8, List.of("Personal Care", "home & cleaning")));

    @Test
    void storeCronOverridesTheCommonOne() {
        assertThat(properties.cron("METRO")).isEqualTo("0 30 5 * * *");
    }

    @Test
    void commonCronWhenTheStoreHasNone() {
        assertThat(properties.cron("SKLAVENITIS_WOLT_KATHOLIKI")).isEqualTo("0 0 4 * * *");
        assertThat(properties.cron("UNKNOWN")).isEqualTo("0 0 4 * * *");
    }

    @Test
    void nonFoodCategoriesAreMatchedCaseInsensitively() {
        assertThat(properties.matching().nonFood("Personal Care / HAIRCARE")).isTrue();
        assertThat(properties.matching().nonFood("Home & Cleaning / DISHWASHING")).isTrue();
        assertThat(properties.matching().nonFood("Pantry / SALT")).isFalse();
        assertThat(properties.matching().nonFood(null)).isFalse();
    }

    @Test
    void storeIsEnabledUnlessDisabledExplicitly() {
        assertThat(properties.enabled("METRO")).isTrue();
        assertThat(properties.enabled("SKLAVENITIS_WOLT_KATHOLIKI")).isTrue();
        assertThat(properties.enabled("UNKNOWN")).isTrue();
        assertThat(properties.enabled("LIDL")).isFalse();
    }
}
