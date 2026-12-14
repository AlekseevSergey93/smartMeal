package org.smart.meal.pricing.sync;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * {@code smartmeal.pricing.*}: schedule and safety limits of the store sync, per-store settings
 * (key — store code in lower case), HTTP of scrapers and the matching threshold.
 */
@ConfigurationProperties("smartmeal.pricing")
public record PricingProperties(Sync sync, Map<String, StoreSettings> stores, Http http, Matching matching) {

    /** Cron expression that disables a schedule (Spring {@code Scheduled.CRON_DISABLED}). */
    public static final String DISABLED = "-";

    public PricingProperties {
        stores = stores == null ? Map.of() : Map.copyOf(stores);
    }

    /** A store is synchronized unless it is disabled explicitly. */
    public boolean enabled(String storeCode) {
        StoreSettings store = settings(storeCode);
        return store == null || store.enabled() == null || store.enabled();
    }

    /** Own cron of the store or the common one. */
    public String cron(String storeCode) {
        StoreSettings store = settings(storeCode);
        return store != null && store.cron() != null && !store.cron().isBlank() ? store.cron() : sync.cron();
    }

    private StoreSettings settings(String storeCode) {
        return stores.get(storeCode.toLowerCase(Locale.ROOT));
    }

    /**
     * @param maxDisappearRatio a run is aborted when a larger share of active products disappeared (NFR-03)
     * @param snapshotRetention snapshots of older runs are deleted
     * @param lockAtMostFor     ShedLock safety: a lock of a crashed node is released after this time
     */
    public record Sync(String cron, double maxDisappearRatio, Duration snapshotRetention, Duration lockAtMostFor) {
    }

    public record StoreSettings(Boolean enabled, String cron) {
    }

    public record Http(Duration requestInterval, Duration timeout, String userAgent) {
    }

    /**
     * @param autoThreshold      confidence from which a match is accepted without moderation
     * @param nonFoodCategories  source categories that are never matched with ingredients (case-insensitive
     *                           parts of {@code store_product.category}, e.g. "Personal Care")
     */
    public record Matching(double autoThreshold, List<String> nonFoodCategories) {

        public Matching {
            nonFoodCategories = nonFoodCategories == null ? List.of()
                    : nonFoodCategories.stream().map(c -> c.toLowerCase(Locale.ROOT)).toList();
        }

        public boolean nonFood(String category) {
            if (category == null) {
                return false;
            }
            String lower = category.toLowerCase(Locale.ROOT);
            return nonFoodCategories.stream().anyMatch(lower::contains);
        }
    }
}
