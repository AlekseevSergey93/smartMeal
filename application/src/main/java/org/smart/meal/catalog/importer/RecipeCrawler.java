package org.smart.meal.catalog.importer;

import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.smart.meal.catalog.RecipeSource;
import org.smart.meal.catalog.domain.RawRecipe;
import org.smart.meal.catalog.domain.RawRecipeRepository;
import org.smart.meal.catalog.domain.RecipeRepository;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** CRAWL stores raw JSON-LD only. PILOT also parses it and counts successfully saved recipes. */
@Component
public class RecipeCrawler {
    private static final Logger log = LoggerFactory.getLogger(RecipeCrawler.class);
    private final SitemapReader sitemapReader;
    private final SourceHttpClient http;
    private final JsonLdRecipeExtractor extractor;
    private final RawRecipeRepository rawRecipes;
    private final RecipeRepository recipes;
    private final RawRecipeImporter importer;
    private final CatalogImportProperties properties;

    RecipeCrawler(SitemapReader sitemapReader, SourceHttpClient http, JsonLdRecipeExtractor extractor,
                  RawRecipeRepository rawRecipes, RecipeRepository recipes, RawRecipeImporter importer,
                  CatalogImportProperties properties) {
        this.sitemapReader = sitemapReader;
        this.http = http;
        this.extractor = extractor;
        this.rawRecipes = rawRecipes;
        this.recipes = recipes;
        this.importer = importer;
        this.properties = properties;
    }

    void crawl(RecipeSourceParser parser, boolean pilot) throws IOException {
        RecipeSource source = parser.source();
        String id = pilot ? properties.pilotId() : null;
        int target = properties.maxPages();
        int saved = pilot ? Math.toIntExact(rawRecipes.countBySourceAndPilotIdAndRecipeIdIsNotNull(source, id)) : 0;
        if (pilot && saved >= target) {
            log.info("{} pilot {} already complete ({}/{}), skipping discovery", source, id, saved, target);
            return;
        }
        RawRecipeImporter.Batch batch = pilot ? importer.newBatch() : null;
        if (pilot) {
            // A crash between writing the payload and committing its recipe needs no new HTTP request.
            for (UUID pending : rawRecipes.findPendingPilotIds(source, id)) {
                if (saved >= target) {
                    break;
                }
                if (batch.accept(pending)) {
                    saved++;
                }
            }
            log.info("{} pilot {}: {}/{} already imported", source, id, saved, target);
            if (saved >= target) {
                return;
            }
        }

        List<RecipeSourceParser.Page> pages = parser.pages(sitemapReader, properties.allrecipesDir());
        Set<String> done = new HashSet<>(rawRecipes.findDoneUrls(source));
        done.addAll(recipes.findSourceUrls(source));
        log.info("{}: {} URLs, {} already processed", source, pages.size(), done.size());
        int attempted = 0;
        int fetched = 0;
        int failed = 0;
        int noRecipe = 0;
        int consecutiveFailures = 0;
        long start = System.nanoTime();
        try {
            for (var page : pages) {
                if ((pilot ? saved : attempted) >= target) {
                    break;
                }
                if (!done.add(page.url())) {
                    continue;
                }
                attempted++;
                RawRecipe raw = rawRecipes.findByUrl(page.url()).orElseGet(() -> new RawRecipe(source, page.url()));
                raw.assignPilot(id);
                try {
                    download(source, page, raw);
                } catch (SourceStoppedException e) {
                    raw.fetchFailed(e.status(), e.getMessage());
                    rawRecipes.save(raw);
                    failed++;
                    throw e;
                } catch (IOException | IllegalArgumentException e) {
                    if (Thread.currentThread().isInterrupted()) {
                        throw new IOException("Import interrupted", e);
                    }
                    raw.fetchFailed(null, e.toString());
                }
                rawRecipes.save(raw);
                boolean success = false;
                switch (raw.getStatus()) {
                    case FETCHED -> {
                        fetched++;
                        success = !pilot || batch.accept(raw.getId());
                        if (pilot && success) {
                            saved++;
                        }
                    }
                    case NO_RECIPE -> noRecipe++;
                    case FETCH_FAILED -> failed++;
                    default -> throw new IllegalStateException("Unexpected status " + raw.getStatus());
                }
                consecutiveFailures = success ? 0 : consecutiveFailures + 1;
                if (consecutiveFailures >= 5) {
                    throw new IOException("Five consecutive unusable pages, check source format and availability");
                }
                if (attempted % 20 == 0) {
                    log.info("{}: attempts={}, fetched={}, pilot saved={}", source, attempted, fetched, saved);
                }
            }
        } finally {
            double elapsed = (System.nanoTime() - start) / 1e9;
            log.info("{}: attempts={}, fetched={}, missing={}, failed={}, pilot saved={}, seconds={}, pages/h={}",
                    source, attempted, fetched, noRecipe, failed, saved, Math.round(elapsed),
                    Math.round(3600 * fetched / Math.max(elapsed, 0.001)));
            if (pilot) {
                batch.report();
            }
        }
        if (pilot && saved < target) {
            log.warn("{} pilot {} exhausted available pages at {}/{}", source, id, saved, target);
        }
    }

    private void download(RecipeSource source, RecipeSourceParser.Page page, RawRecipe raw) throws IOException {
        int status = 200;
        Optional<JsonNode> node;
        if (page.localFile() != null) {
            String content = Files.readString(page.localFile());
            node = page.localFile().toString().endsWith(".html")
                    ? extractor.extract(content) : extractor.extractJson(content);
            if (node.isEmpty()) {
                throw new IOException("No Recipe in local file " + page.localFile());
            }
        } else {
            var response = http.fetch(source, URI.create(page.url()));
            status = response.status();
            if (status == 404 || status == 410) {
                raw.noRecipe(status);
                return;
            }
            if (!response.ok()) {
                raw.fetchFailed(status, "HTTP " + status);
                return;
            }
            node = extractor.extract(response.bodyAsString());
        }
        if (node.isPresent()) {
            raw.fetched(status, node.get().toString());
        } else {
            raw.noRecipe(status);
        }
    }
}
