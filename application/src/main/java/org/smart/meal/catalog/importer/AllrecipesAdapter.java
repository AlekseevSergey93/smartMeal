package org.smart.meal.catalog.importer;

import org.smart.meal.catalog.RecipeSource;
import org.smart.meal.i18n.AppLocale;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * allrecipes.com. Recipe pages: {@code /recipe/<id>/<slug>/}.
 * <p>
 * Note: the site's terms and robots.txt prohibit automated scraping without written permission
 * (see docs/architecture.md, ADR-4). The adapter exists at the owner's explicit decision and is not
 * crawled by default ({@code smartmeal.catalog.import.sources} defaults to EDA_RU only).
 */
@Component
class AllrecipesAdapter implements RecipeSourceAdapter {

    private static final Pattern RECIPE_URL =
            Pattern.compile("^https://www\\.allrecipes\\.com/recipe/(\\d+)/([a-z0-9-]+)/?$");

    @Override
    public RecipeSource source() {
        return RecipeSource.ALLRECIPES;
    }

    @Override
    public AppLocale locale() {
        return AppLocale.EN;
    }

    @Override
    public URI sitemapIndex() {
        return URI.create("https://www.allrecipes.com/sitemap.xml");
    }

    @Override
    public boolean isRecipeSitemap(String sitemapUrl) {
        // sitemap files are not split by content type; recipe pages are filtered by URL
        return true;
    }

    @Override
    public boolean isRecipeUrl(String url) {
        return RECIPE_URL.matcher(url).matches();
    }

    /** {@code /recipe/228823/quick-beef-stir-fry/} -> {@code quick_beef_stir_fry_228823}. */
    @Override
    public String recipeCode(String url) {
        Matcher m = RECIPE_URL.matcher(url);
        if (!m.matches()) {
            throw new IllegalArgumentException("Not an allrecipes recipe URL: " + url);
        }
        return (m.group(2).replace('-', '_') + "_" + m.group(1)).toLowerCase(Locale.ROOT);
    }
}
