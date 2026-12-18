package org.smart.meal.catalog.importer;

import org.smart.meal.catalog.RecipeSource;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

/** Import is disabled unless stages are explicitly selected. PILOT counts new parsed recipes per source. */
@ConfigurationProperties(prefix = "smartmeal.catalog.import")
public record CatalogImportProperties(
        @DefaultValue List<ImportStage> stages,
        @DefaultValue("EDA_RU") List<RecipeSource> sources,
        @DefaultValue("200") int maxPages,
        @DefaultValue("pilot-1") String pilotId,
        Duration requestInterval,
        @DefaultValue RequestDelay requestDelay,
        @DefaultValue Retry retry,
        @DefaultValue("30s") Duration timeout,
        @DefaultValue("SmartMealBot/0.1 (personal meal planner)") String userAgent,
        @DefaultValue("500") int maxImages,
        @DefaultValue Images images,
        @DefaultValue("./data/reports") Path reportDir
) {
    public CatalogImportProperties {
        if (maxPages < 1 || maxImages < 0 || pilotId.isBlank() || pilotId.length() > 128) {
            throw new IllegalArgumentException("Invalid import limit or pilot id");
        }
        // Compatibility with deployments that configured a fixed request interval.
        if (requestInterval != null) {
            requestDelay = new RequestDelay(requestInterval, requestInterval, Duration.ZERO);
        }
    }

    public record RequestDelay(@DefaultValue("1s") Duration min, @DefaultValue("3s") Duration max,
                               @DefaultValue("500ms") Duration jitter) {
        public RequestDelay {
            if (min.isNegative() || max.compareTo(min) < 0 || jitter.isNegative()) {
                throw new IllegalArgumentException("Invalid request delay");
            }
        }
    }

    public record Retry(@DefaultValue("3") int maxAttempts, @DefaultValue("15m") Duration initialBackoff) {
        public Retry {
            if (maxAttempts < 1 || initialBackoff.isNegative() || initialBackoff.isZero()) {
                throw new IllegalArgumentException("Invalid retry policy");
            }
        }
    }

    public record Images(@DefaultValue("true") boolean main, @DefaultValue("false") boolean steps) {
    }
}
