package org.smart.meal.pricing.scraper;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.smart.meal.pricing.domain.StoreRepository;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Built once after Flyway. Keep disabled stores addressable so the admin API can distinguish 409 from 404. */
@Component
public class StoreScraperRegistry {

    // The assortment endpoint negotiates the item representation by client version.
    // Without these headers it may return item_ids but omit the corresponding cards.
    private static final Map<String, String> WOLT_HEADERS = Map.of(
            "Platform", "Web", "App-Language", "en",
            "Client-Version", "1.16.167", "ClientVersionNumber", "1.16.167");

    private final Map<String, StoreScraper> byCode;

    StoreScraperRegistry(List<StoreScraper> direct, StoreRepository stores, RateLimitedPricingHttpClient http,
                         ObjectMapper json, ProductImportFilter filter) {
        PricingHttpClient woltHttp = uri -> http.get(uri, WOLT_HEADERS);
        var wolt = stores.findAllByWoltSlugIsNotNull().stream()
                .map(store -> new WoltScraper(store.getCode(), store.getWoltSlug(), woltHttp, json, filter));
        byCode = Stream.concat(direct.stream(), wolt)
                .collect(Collectors.toUnmodifiableMap(s -> s.storeCode().toUpperCase(Locale.ROOT), Function.identity()));
    }

    public Optional<StoreScraper> find(String code) {
        return Optional.ofNullable(byCode.get(code.toUpperCase(Locale.ROOT)));
    }

    public List<String> codes() {
        return List.copyOf(byCode.keySet());
    }
}
