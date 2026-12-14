package org.smart.meal.catalog.importer;

import org.smart.meal.catalog.RecipeSource;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.List;

/**
 * Recipe import settings.
 *
 * @param stages          stages to run on startup, in order (empty = import disabled)
 * @param sources         sources to crawl
 * @param maxPages        max new pages downloaded per source and run
 * @param requestInterval minimal interval between requests to the same host (rate limit)
 * @param maxImages       max recipes whose images are downloaded per run
 */
@ConfigurationProperties(prefix = "smartmeal.catalog.import")
public record CatalogImportProperties(
        @DefaultValue List<ImportStage> stages,
        @DefaultValue({"EDA_RU", "ALLRECIPES"}) List<RecipeSource> sources,
        @DefaultValue("200") int maxPages,
        @DefaultValue("1s") Duration requestInterval,
        @DefaultValue("30s") Duration timeout,
        @DefaultValue("SmartMealBot/0.1 (personal meal planner)") String userAgent,
        @DefaultValue("500") int maxImages
) {
}
