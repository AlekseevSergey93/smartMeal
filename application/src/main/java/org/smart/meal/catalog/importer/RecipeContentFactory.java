package org.smart.meal.catalog.importer;

import org.smart.meal.catalog.domain.Ingredient;
import org.smart.meal.catalog.domain.RecipeContent;
import org.smart.meal.catalog.domain.RecipeIngredient;
import org.smart.meal.i18n.AppLocale;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Builds domain recipe content from parsed JSON-LD: parses ingredient lines, matches them with
 * canonical ingredients, converts amounts to grams per portion and classifies the recipe.
 */
@Component
public class RecipeContentFactory {

    private final IngredientLineParser lineParser;

    public RecipeContentFactory(IngredientLineParser lineParser) {
        this.lineParser = lineParser;
    }

    public RecipeContent create(ParsedRecipe parsed, AppLocale locale, IngredientMatcher matcher, MatchingStats stats) {
        if (parsed.servings() == null) {
            throw new RecipeParseException("Recipe has no numeric recipeYield (servings)");
        }
        int servings = parsed.servings();

        List<RecipeIngredient> ingredients = new ArrayList<>();
        List<MatchingStats.Line> matching = new ArrayList<>();
        for (String line : parsed.ingredientLines()) {
            ParsedIngredientLine parsedLine = lineParser.parse(line, locale);
            Optional<Ingredient> ingredient = matcher.match(parsedLine.name(), locale);
            BigDecimal gramsPerPortion = gramsPerPortion(parsedLine, ingredient.orElse(null), servings);
            matching.add(new MatchingStats.Line(parsedLine.name(), parsedLine.originalText(),
                    ingredient.map(Ingredient::getCode).orElse(null), unitLabel(parsedLine), gramsPerPortion != null));
            ingredients.add(new RecipeIngredient(
                    ingredient.map(Ingredient::getId).orElse(null),
                    truncate(parsedLine.name(), 512),
                    parsedLine.quantity(),
                    parsedLine.unit(),
                    gramsPerPortion,
                    parsedLine.toTaste(),
                    truncate(parsedLine.originalText(), 1024)));
        }
        stats.recordRecipe(matching);

        List<RecipeContent.StepContent> steps = parsed.steps().stream()
                .map(s -> new RecipeContent.StepContent(s.text(), null, s.imageUrl()))
                .toList();
        List<String> stepTexts = parsed.steps().stream().map(ParsedRecipe.Step::text).toList();

        return new RecipeContent(
                truncate(parsed.name(), 512),
                parsed.description(),
                servings,
                parsed.totalTimeMin(),
                RecipeClassifier.difficulty(parsed.totalTimeMin(), steps.size(), ingredients.size()),
                RecipeClassifier.cuisine(parsed.cuisines()),
                RecipeClassifier.mealCategory(parsed.categories(), parsed.name(),
                        ingredients.stream().map(RecipeIngredient::getName).toList(), stepTexts),
                parsed.imageUrl(),
                parsed.kcal(),
                parsed.keywords(),
                ingredients,
                steps,
                RecipeClassifier.equipment(stepTexts));
    }

    private static BigDecimal gramsPerPortion(ParsedIngredientLine line, Ingredient ingredient, int servings) {
        if (line.toTaste() && line.quantity() == null) {
            return BigDecimal.ZERO;
        }
        return UnitConverter.toGrams(line.quantity(), line.unit(), ingredient)
                .map(total -> total.divide(BigDecimal.valueOf(servings), 2, RoundingMode.HALF_UP))
                .orElse(null);
    }

    private static String unitLabel(ParsedIngredientLine line) {
        if (line.unit() != null) {
            return line.unit().name();
        }
        return line.quantity() == null ? MatchingStats.Line.NO_AMOUNT : MatchingStats.Line.UNRECOGNIZED;
    }

    private static String truncate(String value, int max) {
        return value != null && value.length() > max ? value.substring(0, max) : value;
    }
}
