package org.smart.meal.catalog.enrichment;

import org.smart.meal.catalog.domain.Recipe;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/** Source omissions confirmed by comparing the list with the title and instructions. Never invent missing lines. */
final class ReviewedRecipeGaps {

    private static final Map<String, List<String>> MISSING = load("/reviewed-recipe-gaps.tsv");
    private static final Map<String, List<String>> HOLDS = load("/reviewed-recipe-holds.tsv");

    private ReviewedRecipeGaps() {}

    static boolean unresolved(Recipe recipe) {
        String url = recipe.getSourceUrl();
        if (url == null) {
            return false;
        }
        List<String> unresolved = HOLDS.get(url);
        if (unresolved != null && recipe.getIngredients().stream().anyMatch(line ->
                unresolved.contains(normalize(line.getOriginalText())))) {
            return true;
        }
        List<String> expected = MISSING.get(url);
        if (expected == null) {
            return false;
        }
        return expected.stream().anyMatch(name -> recipe.getIngredients().stream().noneMatch(line ->
                name.equals(normalize(line.getName())) && !line.isToTaste()
                        && line.getGramsPerPortion() != null && line.getGramsPerPortion().signum() > 0));
    }

    private static String normalize(String name) {
        return name.toLowerCase(Locale.ROOT).replace('ё', 'е');
    }

    private static Map<String, List<String>> load(String path) {
        Map<String, List<String>> result = new HashMap<>();
        var stream = ReviewedRecipeGaps.class.getResourceAsStream(path);
        try (var reader = new BufferedReader(new InputStreamReader(Objects.requireNonNull(stream), StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null; ) {
                if (line.isBlank() || line.startsWith("#")) {
                    continue;
                }
                String[] fields = line.split("\t", -1);
                if (fields.length != 3 || fields[0].isBlank() || fields[2].isBlank()) {
                    throw new IllegalStateException("Invalid reviewed recipe gap: " + line);
                }
                var names = List.of(normalize(fields[1]).split("\\|", -1));
                if (names.stream().anyMatch(String::isBlank) || result.put(fields[0], names) != null) {
                    throw new IllegalStateException("Invalid or duplicate recipe gap: " + line);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return Map.copyOf(result);
    }
}
