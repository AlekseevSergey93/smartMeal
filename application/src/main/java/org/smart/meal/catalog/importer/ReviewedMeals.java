package org.smart.meal.catalog.importer;

import org.smart.meal.catalog.MealCategory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/** Explicitly reviewed meals in non-meal sections. Require both ingredients to avoid title collisions. */
final class ReviewedMeals {
    private record Key(String section, String title) {}
    private record Rule(String first, String second, MealCategory category) {}

    private static final Map<Key, Rule> RULES = load();

    private ReviewedMeals() {}

    static MealCategory find(String section, String title, Collection<String> ingredients) {
        Rule rule = RULES.get(new Key(section, title));
        return rule != null && ingredients.contains(rule.first()) && ingredients.contains(rule.second())
                ? rule.category() : null;
    }

    private static Map<Key, Rule> load() {
        Map<Key, Rule> rules = new HashMap<>();
        var stream = ReviewedMeals.class.getResourceAsStream("/reviewed-meal-categories.tsv");
        try (var reader = new BufferedReader(new InputStreamReader(Objects.requireNonNull(stream), StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null; ) {
                if (line.isBlank() || line.startsWith("#")) {
                    continue;
                }
                String[] fields = line.split("\t", -1);
                if (fields.length != 5 || java.util.Arrays.stream(fields).anyMatch(String::isBlank)) {
                    throw new IllegalStateException("Invalid reviewed meal: " + line);
                }
                Rule rule = new Rule(fields[2], fields[3], MealCategory.valueOf(fields[4]));
                if (!MealCategory.STANDALONE.contains(rule.category())
                        || rules.put(new Key(fields[0], fields[1]), rule) != null) {
                    throw new IllegalStateException("Invalid or duplicate reviewed meal: " + line);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return Map.copyOf(rules);
    }
}
