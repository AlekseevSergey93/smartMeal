package org.smart.meal.catalog.importer;

import com.fasterxml.jackson.databind.JsonNode;
import org.smart.meal.catalog.RecipeSource;
import org.smart.meal.i18n.AppLocale;

import java.io.IOException;
import java.net.URI;
import java.util.List;

/**
 * Source-specific discovery, URL identity and field mapping. Parsers share schema.org handling.
 */
public interface RecipeSourceParser {

    default List<String> recipeUrls(SitemapReader reader) throws IOException {
        return reader.readUrls(source(), sitemapIndex(), this::isRecipeSitemap, this::isRecipeUrl);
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
