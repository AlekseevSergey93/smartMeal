package org.smart.meal.catalog.importer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.smart.meal.catalog.RecipeSource;
import org.smart.meal.catalog.dedup.RecipeDeduplicator;
import org.smart.meal.catalog.enrichment.IngredientNutrientImporter;
import org.smart.meal.catalog.enrichment.RecipeRecalculator;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.ExitCodeGenerator;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Runs the configured import stages on startup ({@code smartmeal.catalog.import.stages}), e.g.
 * {@code --smartmeal.catalog.import.stages=CRAWL,PARSE,NUTRIENTS,DEDUP,TRANSLATE,IMAGES}.
 * Nothing runs by default. The web server is already up while stages run.
 */
@Component
class CatalogImportRunner implements ApplicationRunner, ExitCodeGenerator {

    private static final Logger log = LoggerFactory.getLogger(CatalogImportRunner.class);
    private static final DateTimeFormatter REPORT_TIME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private final CatalogImportProperties properties;
    private final Map<RecipeSource, RecipeSourceParser> parsers;
    private final RecipeCrawler crawler;
    private final RawRecipeImporter importer;
    private final IngredientNutrientImporter nutrientImporter;
    private final RecipeRecalculator recalculator;
    private final RecipeDeduplicator deduplicator;
    private final RecipeTranslator translator;
    private final RecipeImageDownloader imageDownloader;
    private final JdbcTemplate jdbc;
    private final SourceHttpClient http;
    private final Set<RecipeSource> stopped = ConcurrentHashMap.newKeySet();
    private boolean failed;

    CatalogImportRunner(CatalogImportProperties properties, List<RecipeSourceParser> parsers, RecipeCrawler crawler,
                        RawRecipeImporter importer, IngredientNutrientImporter nutrientImporter,
                        RecipeRecalculator recalculator, RecipeDeduplicator deduplicator, RecipeTranslator translator,
                        RecipeImageDownloader imageDownloader, JdbcTemplate jdbc, SourceHttpClient http) {
        this.http = http;
        this.jdbc = jdbc;
        this.properties = properties;
        this.parsers = parsers.stream().collect(Collectors.toMap(RecipeSourceParser::source, Function.identity()));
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
                failed = true;
                log.error("Catalog import stage {} failed, remaining stages skipped", stage, e);
                break;
            }
        }
        for (RecipeSource source : properties.sources()) {
            var stats = jdbc.queryForList("""
                    SELECT r.status, count(*) AS total, count(r.image_path) AS with_cover,
                           count(*) FILTER (WHERE raw.pilot_id = ?) AS in_pilot
                    FROM recipe r LEFT JOIN raw_recipe raw ON raw.url = r.source_url
                    WHERE r.source = ? GROUP BY r.status ORDER BY r.status
                    """, properties.pilotId(), source.name());
            log.info("{} summary: HTTP={}, recipes={} (pilot {})", source, http.responseCounts(source),
                    stats, properties.pilotId());
        }
        log.info("Catalog import finished. Stopped sources: {}", stopped);
    }

    @Override
    public int getExitCode() {
        if (failed) {
            return 1;
        }
        return stopped.isEmpty() ? 0 : 2;
    }

    void run(ImportStage stage) {
        log.info("Catalog import stage {} started", stage);
        switch (stage) {
            case CRAWL, PILOT, IMAGES -> {
                try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
                    properties.sources().stream().distinct().filter(s -> !stopped.contains(s))
                            .forEach(source -> workers.execute(() -> runSource(source, stage)));
                }
            }
            case PARSE, REPARSE -> importer.importRaw(properties.sources(), stage == ImportStage.REPARSE);
            case MATCHING_REPORT -> {
                String time = REPORT_TIME.format(LocalDateTime.now());
                importer.matchingReport(properties.sources(),
                        properties.reportDir().resolve("unmatched-ingredients-" + time + ".csv"),
                        properties.reportDir().resolve("unweighed-ingredients-" + time + ".csv"));
            }
            case NUTRIENTS -> {
                nutrientImporter.importMissing();
                recalculator.recalculateAll();
            }
            case RECALCULATE -> recalculator.recalculateAll();
            case DEDUP -> deduplicator.deduplicate();
            case TRANSLATE -> translator.translateMissing();
        }
    }

    private void runSource(RecipeSource source, ImportStage stage) {
        if (stage == ImportStage.IMAGES && properties.maxImages() == 0) {
            return;
        }
        try {
            // A session lock spans the job, not a transaction. PostgreSQL releases it on disconnect.
            jdbc.execute((ConnectionCallback<Void>) connection -> {
                String key = "smartmeal.catalog." + source.name();
                if (!lock(connection, "pg_try_advisory_lock", key)) {
                    throw new IllegalStateException("Another import is running for " + source);
                }
                try {
                    if (stage == ImportStage.IMAGES) {
                        imageDownloader.downloadMissing(source, properties.maxImages());
                    } else {
                        crawler.crawl(parsers.get(source), stage == ImportStage.PILOT);
                    }
                } catch (IOException e) {
                    stopped.add(source);
                    log.warn("{} stopped during {}: {}", source, stage, e.getMessage());
                } finally {
                    lock(connection, "pg_advisory_unlock", key);
                }
                return null;
            });
        } catch (RuntimeException | LinkageError e) {
            stopped.add(source);
            log.error("{} stopped during {}", source, stage, e);
        }
    }

    private static boolean lock(Connection connection, String function, String key) throws SQLException {
        try (var statement = connection.prepareStatement("SELECT " + function + "(hashtext(?))")) {
            statement.setString(1, key);
            try (var rs = statement.executeQuery()) {
                rs.next();
                return rs.getBoolean(1);
            }
        }
    }
}
