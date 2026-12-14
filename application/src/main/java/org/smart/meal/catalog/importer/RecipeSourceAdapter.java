package org.smart.meal.catalog.importer;

import org.smart.meal.catalog.RecipeSource;
import org.smart.meal.i18n.AppLocale;

import java.net.URI;

/**
 * Thin site-specific part of the import: where recipe URLs are listed and how to recognise them.
 * Parsing is shared because all supported sites publish schema.org/Recipe JSON-LD.
 */
public interface RecipeSourceAdapter {

    RecipeSource source();

    /** Language of the recipes on the site. */
    AppLocale locale();

    URI sitemapIndex();

    /** Whether a nested sitemap of the index can contain recipe pages. */
    boolean isRecipeSitemap(String sitemapUrl);

    boolean isRecipeUrl(String url);

    /** Stable unique EN code of a recipe derived from its URL. */
    String recipeCode(String url);
}
