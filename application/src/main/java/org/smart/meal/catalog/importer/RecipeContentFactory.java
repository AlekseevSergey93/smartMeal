package org.smart.meal.catalog.importer;

import org.smart.meal.catalog.domain.Ingredient;
import org.smart.meal.catalog.domain.Recipe;
import org.smart.meal.catalog.domain.RecipeContent;
import org.smart.meal.catalog.domain.RecipeIngredient;
import org.smart.meal.i18n.AppLocale;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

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

    public RecipeContent create(ParsedRecipe parsed, AppLocale locale, IngredientMatcher matcher, MatchingStats stats,
                                String sourceUrl) {
        if (parsed.servings() == null) {
            throw new RecipeParseException("Recipe has no numeric recipeYield (servings)");
        }
        int servings = parsed.servings();
        List<String> stepTexts = parsed.steps().stream().map(ParsedRecipe.Step::text).toList();

        List<RecipeIngredient> ingredients = new ArrayList<>();
        List<MatchingStats.Line> matching = new ArrayList<>();
        List<String> lines = parsed.ingredientLines();
        if (locale == AppLocale.RU && sourceUrl != null) {
            lines = ReviewedRecipeIngredients.complete(sourceUrl, lines, stepTexts);
        }
        for (String line : lines) {
            ParsedIngredientLine parsedLine = lineParser.parse(line, locale);
            var review = ReviewedRecipeIngredients.review(locale == AppLocale.RU ? sourceUrl : null, parsedLine, stepTexts);
            ParsedIngredientLine calculation = review.calculation();
            Optional<Ingredient> ingredient = match(calculation, locale, stepTexts, matcher);
            BigDecimal gramsPerPortion = gramsPerPortion(calculation, ingredient.orElse(null), servings, stepTexts);
            matching.add(new MatchingStats.Line(parsedLine.name(), parsedLine.originalText(),
                    ingredient.map(Ingredient::getCode).orElse(null), unitLabel(parsedLine), gramsPerPortion != null));
            ingredients.add(new RecipeIngredient(
                    ingredient.map(Ingredient::getId).orElse(null),
                    truncate(parsedLine.name(), 512),
                    parsedLine.quantity(),
                    parsedLine.unit(),
                    gramsPerPortion,
                    parsedLine.toTaste(),
                    truncate(parsedLine.originalText(), 1024), review.ediblePerPortion(servings)));
        }
        stats.recordRecipe(matching);

        List<RecipeContent.StepContent> steps = parsed.steps().stream()
                .map(s -> new RecipeContent.StepContent(s.text(), null, s.imageUrl()))
                .toList();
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

    private static Optional<Ingredient> match(ParsedIngredientLine line, AppLocale locale, List<String> steps,
                                               IngredientMatcher matcher) {
        String name = locale == AppLocale.RU ? ChickpeaPreparation.name(line.name(), line.unit(), steps) : line.name();
        return matcher.match(name, locale);
    }

    /** V34. Only reweigh reviewed source lines that are still bound to their old dictionary entry. */
    public static void refreshSplitIngredients(Recipe recipe, Map<UUID, Ingredient> ingredients, IngredientMatcher matcher) {
        List<String> steps = null;
        var lines = recipe.getIngredients();
        for (int pos = 0; pos < lines.size(); pos++) {
            RecipeIngredient old = lines.get(pos);
            Ingredient parent = old.isMatched() ? ingredients.get(old.getIngredientId()) : null;
            if (parent == null || old.hasReviewedYield() || !splitLine(parent.getCode(), old.getName())) {
                continue;
            }
            if (steps == null) {
                steps = recipe.getSteps().stream().map(s -> s.text(AppLocale.RU).orElse("")).toList();
            }
            var line = new ParsedIngredientLine(old.getOriginalText(), old.getName(), old.getQuantity(),
                    old.getUnit(), old.isToTaste());
            Ingredient target = match(line, AppLocale.RU, steps, matcher).orElseThrow();
            if (!target.getId().equals(parent.getId())) {
                lines.set(pos, new RecipeIngredient(target.getId(), line.name(), line.quantity(), line.unit(),
                        gramsPerPortion(line, target, recipe.getServings(), steps), line.toTaste(), line.originalText()));
            }
        }
    }

    private static boolean splitLine(String parent, String name) {
        return switch (parent) {
            case "chickpeas" -> switch (name.toLowerCase(Locale.ROOT)) {
                case "нут", "консервированный нут", "проростки гороха нут", "пюре из нута", "коричневый нут" -> true;
                default -> false;
            };
            case "bread" -> name.equalsIgnoreCase("Пита");
            case "sesame" -> name.equalsIgnoreCase("Тахини") || name.equalsIgnoreCase("Кунжутная паста");
            case "gluten_free_flour" -> name.equalsIgnoreCase("Нутовая мука");
            default -> false;
        };
    }

    private static BigDecimal gramsPerPortion(ParsedIngredientLine line, Ingredient ingredient,
                                               int servings, List<String> steps) {
        if (line.toTaste() && line.quantity() == null) {
            return BigDecimal.ZERO;
        }
        return UnitConverter.recipeGrams(line, ingredient, servings, steps)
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
