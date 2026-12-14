package org.smart.meal.nutrition.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * USDA FoodData Central API settings. {@code DEMO_KEY} works but is heavily rate limited;
 * get a free key at https://fdc.nal.usda.gov/api-key-signup and set {@code FDC_API_KEY}.
 */
@ConfigurationProperties(prefix = "smartmeal.nutrition.fdc")
public record FdcProperties(
        @DefaultValue("https://api.nal.usda.gov/fdc/v1") String baseUrl,
        @DefaultValue("DEMO_KEY") String apiKey,
        @DefaultValue("Foundation,SR Legacy") String dataTypes,
        @DefaultValue("500ms") Duration requestInterval,
        @DefaultValue("10s") Duration timeout
) {
}
