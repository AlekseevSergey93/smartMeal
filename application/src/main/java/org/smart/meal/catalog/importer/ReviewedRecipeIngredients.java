package org.smart.meal.catalog.importer;

import org.smart.meal.i18n.AppLocale;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Resolve ambiguous source lines only in the reviewed recipe and while its instructions still agree. */
final class ReviewedRecipeIngredients {

    private record Line(String url, String original) {}
    private record Review(List<String> stepFragments, ParsedIngredientLine calculation) {}

    private static final Map<Line, Review> REVIEWS = load();

    private ReviewedRecipeIngredients() {}

    static ParsedIngredientLine resolve(String url, ParsedIngredientLine line, List<String> steps) {
        Review review = REVIEWS.get(new Line(url, line.originalText()));
        if (review != null && review.stepFragments().stream()
                .allMatch(fragment -> steps.stream().anyMatch(step -> step.contains(fragment)))) {
            return review.calculation();
        }
        return line;
    }

    private static Map<Line, Review> load() {
        Map<Line, Review> reviews = new HashMap<>();
        IngredientLineParser parser = new IngredientLineParser();
        try {
            var resource = new ClassPathResource("reviewed-recipe-ingredients.tsv");
            for (String row : resource.getContentAsString(StandardCharsets.UTF_8).lines().toList()) {
                if (row.isBlank() || row.startsWith("#")) {
                    continue;
                }
                String[] fields = row.split("\t", -1);
                if (fields.length != 4 || Arrays.stream(fields).anyMatch(String::isBlank)) {
                    throw new IllegalStateException("Invalid recipe ingredient review: " + row);
                }
                List<String> fragments = List.of(fields[2].split("\\|", -1));
                ParsedIngredientLine calculation = parser.parse(fields[3], AppLocale.RU);
                if (fragments.stream().anyMatch(String::isBlank) || calculation.unit() == null
                        || calculation.quantity() == null || calculation.quantity().signum() <= 0
                        || reviews.put(new Line(fields[0], fields[1]), new Review(fragments, calculation)) != null) {
                    throw new IllegalStateException("Invalid or duplicate recipe ingredient review: " + row);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return Map.copyOf(reviews);
    }
}
