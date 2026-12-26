package org.smart.meal.catalog.enrichment;

import org.smart.meal.catalog.domain.Ingredient;
import org.smart.meal.catalog.domain.NutrientSource;
import org.smart.meal.catalog.domain.RecipeIngredient;
import org.smart.meal.nutrition.NutritionFacts;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Offline FDC profiles for recipe calculations only. Manual ingredient values stay intact. */
final class UsdaRecipeNutrients {
    private record Key(String code, String name) {}

    private static final Map<Key, NutritionFacts> PROFILES = load();

    private UsdaRecipeNutrients() {}

    static Optional<NutritionFacts> per100g(Ingredient ingredient, RecipeIngredient line) {
        String code = ingredient.getCode();
        NutritionFacts exact = PROFILES.get(new Key(code, normalize(line.getName())));
        if (line.hasReviewedYield()) {
            return Optional.ofNullable(exact);
        }
        if (ingredient.getNutrientSource() == NutrientSource.FDC) {
            if (code.equals("sour_cream") && exact != null) {
                return Optional.of(exact);
            }
            return ingredient.nutritionPer100g();
        }
        return Optional.ofNullable(exact != null ? exact : PROFILES.get(new Key(code, "*")));
    }

    private static String normalize(String text) {
        return text.strip().toLowerCase(Locale.ROOT).replace('ё', 'е');
    }

    private static Map<Key, NutritionFacts> load() {
        Map<Key, NutritionFacts> profiles = new HashMap<>();
        var stream = UsdaRecipeNutrients.class.getResourceAsStream("/usda-recipe-nutrients.tsv");
        try (var reader = new BufferedReader(new InputStreamReader(Objects.requireNonNull(stream), StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null; ) {
                if (line.isBlank() || line.startsWith("#")) {
                    continue;
                }
                String[] row = line.split("\t", -1);
                if (row.length != 9 || row[0].isBlank() || !row[2].matches("[1-9][0-9]*") || row[8].isBlank()) {
                    throw new IllegalStateException("Invalid USDA profile: " + line);
                }
                NutritionFacts facts = new NutritionFacts(value(row[3]), value(row[4]), value(row[5]), value(row[6]),
                        row[7].isBlank() ? BigDecimal.ZERO : value(row[7]), BigDecimal.ZERO, BigDecimal.ZERO);
                for (String name : row[1].split("\\|", -1)) {
                    Key key = new Key(row[0], normalize(name));
                    if (name.isBlank() || profiles.putIfAbsent(key, facts) != null) {
                        throw new IllegalStateException("Missing or duplicate USDA mapping: " + line);
                    }
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read USDA recipe nutrients", e);
        }
        return Map.copyOf(profiles);
    }

    private static BigDecimal value(String raw) {
        BigDecimal value = new BigDecimal(raw);
        if (value.signum() < 0) {
            throw new IllegalStateException("Negative USDA nutrient: " + raw);
        }
        return value;
    }
}
