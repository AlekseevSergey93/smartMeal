package org.smart.meal.catalog.importer;

import com.fasterxml.jackson.databind.JsonNode;
import org.smart.meal.catalog.RecipeSource;
import org.smart.meal.i18n.AppLocale;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * eda.ru (now served from eda.rambler.ru). Recipe pages: {@code /recepty/<section>/<slug>-<id>};
 * recipe sitemaps: {@code map_RecipePagesGroup_*.xml.gz}.
 */
@Component
class EdaRuParser implements RecipeSourceParser {

    private static final Pattern RECIPE_URL =
            Pattern.compile("^https://eda\\.(?:rambler\\.)?ru/recepty/[^/]+/([a-z0-9-]+-\\d+)/?$");

    @Override
    public ParsedRecipe parse(JsonNode recipe, JsonLdRecipeParser parser) {
        // The source publishes a shared placeholder as a photo on recipes without a cover.
        return parser.parse(recipe, url -> !isPlaceholder(url));
    }

    static boolean isPlaceholder(String url) {
        return url != null && url.split("[?#]", 2)[0].endsWith("/no_img.jpg");
    }

    @Override
    public RecipeSource source() {
        return RecipeSource.EDA_RU;
    }

    @Override
    public AppLocale locale() {
        return AppLocale.RU;
    }

    @Override
    public URI sitemapIndex() {
        return URI.create("https://eda.rambler.ru/sitemap-index.xml");
    }

    @Override
    public boolean isRecipeSitemap(String sitemapUrl) {
        return sitemapUrl.contains("RecipePagesGroup");
    }

    @Override
    public boolean isRecipeUrl(String url) {
        return RECIPE_URL.matcher(url).matches();
    }

    /** {@code .../kruassan-s-tuncom-i-ogurcom-191524} -> {@code kruassan_s_tuncom_i_ogurcom_191524}. */
    @Override
    public String recipeCode(String url) {
        Matcher m = RECIPE_URL.matcher(url);
        if (!m.matches()) {
            throw new IllegalArgumentException("Not an eda.ru recipe URL: " + url);
        }
        return m.group(1).replace('-', '_').toLowerCase(Locale.ROOT);
    }
}
