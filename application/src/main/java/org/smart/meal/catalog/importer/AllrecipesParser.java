package org.smart.meal.catalog.importer;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.smart.meal.catalog.RecipeSource;
import org.smart.meal.i18n.AppLocale;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * allrecipes.com. Recipe pages: {@code /recipe/<id>/<slug>/}.
 * <p>
 * (see docs/architecture.md, ADR-4). The project owner confirmed written permission for this source.
 */
@Component
class AllrecipesParser implements RecipeSourceParser {

    private static final Pattern RECIPE_URL =
            Pattern.compile("^https://www\\.allrecipes\\.com/recipe/(\\d+)/([a-z0-9-]+)/?$");

    private static final Pattern LOCAL_FILE = Pattern.compile("(\\d+)-([a-z0-9-]+)\\.(?:html|json|jsonld)");

    @Override
    public List<Page> pages(SitemapReader reader, Path directory) throws IOException {
        if (directory == null) {
            return RecipeSourceParser.super.pages(reader, null);
        }
        List<Page> pages = new ArrayList<>();
        try (var files = Files.list(directory)) {
            for (Path file : files.filter(Files::isRegularFile).sorted().toList()) {
                Matcher match = LOCAL_FILE.matcher(file.getFileName().toString());
                if (match.matches()) {
                    String url = "https://www.allrecipes.com/recipe/" + match.group(1) + "/" + match.group(2) + "/";
                    pages.add(new Page(url, file));
                }
            }
        }
        if (pages.isEmpty()) {
            throw new IOException("No Allrecipes <id>-<slug>.html, .json or .jsonld files in " + directory);
        }
        return pages;
    }

    @Override
    public ParsedRecipe parse(JsonNode recipe, JsonLdRecipeParser parser) {
        if (recipe instanceof ObjectNode object && recipe.path("name").asText("").isBlank()
                && recipe.hasNonNull("headline")) {
            recipe = object.deepCopy().set("name", recipe.get("headline"));
        }
        return parser.parse(recipe);
    }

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
