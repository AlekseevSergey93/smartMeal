package org.smart.meal.catalog.importer;

import org.smart.meal.catalog.domain.MeasureUnit;
import org.smart.meal.i18n.AppLocale;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Resolve ambiguous source lines only in the reviewed recipe and while its instructions still agree. */
final class ReviewedRecipeIngredients {

    private record Line(String url, String original) {}
    record Review(List<String> stepFragments, ParsedIngredientLine calculation, BigDecimal edibleGrams) {
        BigDecimal ediblePerPortion(int servings) {
            return edibleGrams == null ? null : edibleGrams.divide(BigDecimal.valueOf(servings), 2, RoundingMode.HALF_UP);
        }
    }

    private static final Map<Line, Review> REVIEWS = load();

    private ReviewedRecipeIngredients() {}

    // Require the entire original list. Even a partially repaired source must never get a second filling.
    static List<String> complete(String url, List<String> lines, List<String> steps) {
        if (!url.equals("https://eda.rambler.ru/recepty/vypechka-deserty/nezhnij-zavarnoj-tort-so-smetannim-kremom-37694")
                || !lines.stream().map(s -> s.strip().replaceAll("\\s+", " ")).toList().equals(List.of(
                        "Куриное яйцо, 4 штуки", "Вода, 125 мл", "Пшеничная мука, 150 г",
                        "Сливочное масло, 90 г", "Молоко, 125 мл", "Соль, щепотка"))
                || steps.stream().noneMatch(step -> step.contains(
                        "Для крема взбиваем сметану (700 грамм, жирность выше 20%) со стаканом сахара (150 грамм)"))) {
            return lines;
        }
        List<String> completed = new ArrayList<>(lines);
        completed.add("Сметана жирностью выше 20%, 700 г");
        completed.add("Сахар, 150 г");
        return completed;
    }

    static ParsedIngredientLine resolve(String url, ParsedIngredientLine line, List<String> steps) {
        return review(url, line, steps).calculation();
    }

    static Review review(String url, ParsedIngredientLine line, List<String> steps) {
        Review review = REVIEWS.get(new Line(url, line.originalText()));
        if (review != null && review.stepFragments().stream()
                .allMatch(fragment -> steps.stream().anyMatch(step -> step.contains(fragment)))) {
            return review;
        }
        return new Review(List.of(), line, null);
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
                if ((fields.length != 4 && fields.length != 5) || Arrays.stream(fields).anyMatch(String::isBlank)) {
                    throw new IllegalStateException("Invalid recipe ingredient review: " + row);
                }
                List<String> fragments = List.of(fields[2].split("\\|", -1));
                ParsedIngredientLine calculation = parser.parse(fields[3], AppLocale.RU);
                BigDecimal edible = fields.length == 5 ? new BigDecimal(fields[4]) : null;
                if (edible != null && (calculation.unit() != MeasureUnit.G
                        || edible.signum() <= 0 || edible.compareTo(calculation.quantity()) > 0)) {
                    throw new IllegalStateException("Invalid edible weight: " + row);
                }
                if (fragments.stream().anyMatch(String::isBlank) || calculation.unit() == null
                        || calculation.quantity() == null || calculation.quantity().signum() <= 0
                        || reviews.put(new Line(fields[0], fields[1]), new Review(fragments, calculation, edible)) != null) {
                    throw new IllegalStateException("Invalid or duplicate recipe ingredient review: " + row);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return Map.copyOf(reviews);
    }
}
