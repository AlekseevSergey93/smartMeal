package org.smart.meal.catalog.importer;

import com.fasterxml.jackson.databind.JsonNode;
import org.smart.meal.catalog.RecipeSource;
import org.smart.meal.i18n.AppLocale;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.List;

/**
 * Source-specific discovery, URL identity and field mapping. Both parsers share schema.org handling.
 */
public interface RecipeSourceParser {

    record Page(String url, Path localFile) {
    }

    default List<Page> pages(SitemapReader reader, Path localDirectory) throws IOException {
        return reader.readUrls(source(), sitemapIndex(), this::isRecipeSitemap, this::isRecipeUrl)
                .stream().map(url -> new Page(url, null)).toList();
    }

    ParsedRecipe parse(JsonNode recipe, JsonLdRecipeParser parser);

    RecipeSource source();

    /** Language of the recipes on the site. */
    AppLocale locale();

    URI sitemapIndex();

    /** Whether a nested sitemap of the index can contain recipe pages. */
    boolean isRecipeSitemap(String sitemapUrl);

    boolean isRecipeUrl(String url);

    /** Stable recipe code derived from the source URL. */
    String recipeCode(String url);
}
