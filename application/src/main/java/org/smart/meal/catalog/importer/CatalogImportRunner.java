package org.smart.meal.catalog.importer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.smart.meal.catalog.RecipeSource;
import org.smart.meal.catalog.dedup.RecipeDeduplicator;
import org.smart.meal.catalog.enrichment.IngredientNutrientImporter;
import org.smart.meal.catalog.enrichment.RecipeRecalculator;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Runs the configured import stages on startup ({@code smartmeal.catalog.import.stages}), e.g.
 * {@code --smartmeal.catalog.import.stages=CRAWL,PARSE,NUTRIENTS,DEDUP,TRANSLATE,IMAGES}.
 * Nothing runs by default. The web server is already up while stages run.
 */
@Component
class CatalogImportRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(CatalogImportRunner.class);

    private final CatalogImportProperties properties;
    private final Map<RecipeSource, RecipeSourceAdapter> adapters;
    private final RecipeCrawler crawler;
    private final RawRecipeImporter importer;
    private final IngredientNutrientImporter nutrientImporter;
    private final RecipeRecalculator recalculator;
    private final RecipeDeduplicator deduplicator;
    private final RecipeTranslator translator;
    private final RecipeImageDownloader imageDownloader;

    CatalogImportRunner(CatalogImportProperties properties, List<RecipeSourceAdapter> adapters, RecipeCrawler crawler,
                        RawRecipeImporter importer, IngredientNutrientImporter nutrientImporter,
                        RecipeRecalculator recalculator, RecipeDeduplicator deduplicator, RecipeTranslator translator,
                        RecipeImageDownloader imageDownloader) {
        this.properties = properties;
        this.adapters = adapters.stream().collect(Collectors.toMap(RecipeSourceAdapter::source, Function.identity()));
        this.crawler = crawler;
        this.importer = importer;
        this.nutrientImporter = nutrientImporter;
        this.recalculator = recalculator;
        this.deduplicator = deduplicator;
        this.translator = translator;
        this.imageDownloader = imageDownloader;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (properties.stages().isEmpty()) {
            return;
        }
        log.info("Running catalog import stages {}", properties.stages());
        for (ImportStage stage : properties.stages()) {
            try {
                run(stage);
            } catch (Exception e) {
                // later stages depend on earlier ones: stop instead of working on incomplete data
                log.error("Catalog import stage {} failed, remaining stages skipped", stage, e);
                return;
            }
        }
        log.info("Catalog import finished");
    }

    void run(ImportStage stage) throws IOException {
        log.info("Catalog import stage {} started", stage);
        switch (stage) {
            case CRAWL -> {
                for (RecipeSource source : properties.sources()) {
                    crawler.crawl(adapters.get(source), properties.maxPages());
                }
            }
            case PARSE -> importer.importRaw(false);
            case REPARSE -> importer.importRaw(true);
            case NUTRIENTS -> {
                nutrientImporter.importMissing();
                recalculator.recalculateAll();
            }
            case RECALCULATE -> recalculator.recalculateAll();
            case DEDUP -> deduplicator.deduplicate();
            case TRANSLATE -> translator.translateMissing();
            case IMAGES -> imageDownloader.downloadMissing(properties.maxImages());
        }
    }
}
