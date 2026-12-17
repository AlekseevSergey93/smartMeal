package org.smart.meal.pricing.scraper;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Map;

@Configuration(proxyBeanMethods = false)
class WoltStores {

    private final ProductImportFilter filter;

    WoltStores(ProductImportFilter filter) {
        this.filter = filter;
    }

    // The assortment endpoint negotiates the item representation by client version.
    // Without these headers it may return item_ids but omit the corresponding cards.
    private static final Map<String, String> HEADERS = Map.of(
            "Platform", "Web", "App-Language", "en",
            "Client-Version", "1.16.167", "ClientVersionNumber", "1.16.167");

    @Bean
    StoreScraper woltKatholiki(RateLimitedPricingHttpClient http, ObjectMapper json) {
        return scraper("katholiki", http, json);
    }

    @Bean
    StoreScraper woltYpsonas(RateLimitedPricingHttpClient http, ObjectMapper json) {
        return scraper("ypsonas", http, json);
    }

    private StoreScraper scraper(String branch, RateLimitedPricingHttpClient http, ObjectMapper json) {
        return new WoltScraper(branch, uri -> http.get(uri, HEADERS), json, filter);
    }
}
