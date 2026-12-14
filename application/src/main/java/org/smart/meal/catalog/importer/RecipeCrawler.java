package org.smart.meal.catalog.importer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.smart.meal.catalog.domain.RawRecipe;
import org.smart.meal.catalog.domain.RawRecipeRepository;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Set;

/**
 * Downloads recipe pages listed in a source's sitemap and stores their JSON-LD in raw_recipe.
 * Pages already stored are skipped (only failed downloads are retried), so re-running does not
 * crawl the site again.
 */
@Component
public class RecipeCrawler {

    private static final Logger log = LoggerFactory.getLogger(RecipeCrawler.class);

    private final SitemapReader sitemapReader;
    private final HttpFetcher fetcher;
    private final JsonLdRecipeExtractor extractor;
    private final RawRecipeRepository rawRecipes;

    public RecipeCrawler(SitemapReader sitemapReader, HttpFetcher fetcher, JsonLdRecipeExtractor extractor,
                         RawRecipeRepository rawRecipes) {
        this.sitemapReader = sitemapReader;
        this.fetcher = fetcher;
        this.extractor = extractor;
        this.rawRecipes = rawRecipes;
    }

    public CrawlReport crawl(RecipeSourceAdapter adapter, int maxPages) throws IOException {
        List<String> urls = sitemapReader.readUrls(adapter.sitemapIndex(), adapter::isRecipeSitemap, adapter::isRecipeUrl);
        Set<String> done = rawRecipes.findDoneUrls(adapter.source());
        log.info("{}: {} recipe URLs in sitemap, {} already downloaded", adapter.source(), urls.size(), done.size());

        int fetched = 0;
        int noRecipe = 0;
        int failed = 0;
        int attempted = 0;
        for (String url : urls) {
            if (attempted >= maxPages) {
                break;
            }
            if (done.contains(url)) {
                continue;
            }
            attempted++;
            RawRecipe raw = rawRecipes.findByUrl(url).orElseGet(() -> new RawRecipe(adapter.source(), url));
            try {
                HttpFetcher.Response response = fetcher.fetch(URI.create(url));
                if (response.ok()) {
                    var recipe = extractor.extract(response.bodyAsString());
                    if (recipe.isPresent()) {
                        raw.fetched(response.status(), recipe.get().toString());
                        fetched++;
                    } else {
                        raw.noRecipe(response.status());
                        noRecipe++;
                    }
                } else if (response.status() == 404 || response.status() == 410) {
                    raw.noRecipe(response.status());
                    noRecipe++;
                } else {
                    raw.fetchFailed(response.status(), "HTTP " + response.status());
                    failed++;
                }
            } catch (IOException | RuntimeException e) {
                raw.fetchFailed(null, e.toString());
                failed++;
            }
            rawRecipes.save(raw);
            if (attempted % 50 == 0) {
                log.info("{}: downloaded {} of max {} pages", adapter.source(), attempted, maxPages);
            }
        }
        CrawlReport report = new CrawlReport(adapter.source().name(), urls.size(), fetched, noRecipe, failed);
        log.info("Crawl finished: {}", report);
        return report;
    }

    public record CrawlReport(String source, int urlsInSitemap, int fetched, int noRecipe, int failed) {
    }
}
