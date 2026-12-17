package org.smart.meal.catalog.importer;

import com.fasterxml.jackson.databind.JsonNode;
import org.jsoup.Jsoup;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Maps a schema.org/Recipe JSON-LD node to {@link ParsedRecipe}. Handles the value shapes allowed by
 * schema.org: strings or arrays, ImageObject or URL, HowToStep / HowToSection / plain text
 * instructions, ISO-8601 durations. Text is HTML-unescaped and trimmed.
 */
@Component
public class JsonLdRecipeParser {

    private static final Pattern FIRST_NUMBER = Pattern.compile("(\\d+(?:[.,]\\d+)?)");

    public ParsedRecipe parse(JsonNode recipe) {
        return parse(recipe, url -> true);
    }

    ParsedRecipe parse(JsonNode recipe, Predicate<String> acceptCover) {
        String name = text(recipe.get("name"));
        if (name == null || name.isBlank()) {
            throw new RecipeParseException("Recipe has no name");
        }
        List<String> ingredients = new ArrayList<>();
        for (JsonNode line : asArray(recipe.get("recipeIngredient"))) {
            String text = text(line);
            if (text != null && !text.isBlank()) {
                ingredients.add(text);
            }
        }
        if (ingredients.isEmpty()) {
            throw new RecipeParseException("Recipe has no ingredients");
        }
        List<ParsedRecipe.Step> steps = new ArrayList<>();
        collectSteps(recipe.get("recipeInstructions"), steps);

        return new ParsedRecipe(
                name,
                text(recipe.get("description")),
                imageUrl(recipe.get("image"), acceptCover),
                servings(recipe.get("recipeYield")),
                totalTimeMin(recipe),
                texts(recipe.get("recipeCategory")),
                texts(recipe.get("recipeCuisine")),
                keywords(recipe.get("keywords")),
                firstNumber(text(recipe.path("nutrition").get("calories"))),
                ingredients,
                steps);
    }

    private static void collectSteps(JsonNode node, List<ParsedRecipe.Step> steps) {
        if (node == null || node.isNull()) {
            return;
        }
        if (node.isArray()) {
            node.forEach(n -> collectSteps(n, steps));
            return;
        }
        if (node.isTextual()) {
            // plain text instructions: one step per non-empty line
            for (String line : clean(node.asText()).split("\\s*\\n\\s*")) {
                if (!line.isBlank()) {
                    steps.add(new ParsedRecipe.Step(line.trim(), null));
                }
            }
            return;
        }
        if (node.has("itemListElement")) { // HowToSection
            collectSteps(node.get("itemListElement"), steps);
            return;
        }
        String text = text(node.has("text") ? node.get("text") : node.get("name"));
        if (text != null && !text.isBlank()) {
            steps.add(new ParsedRecipe.Step(text, imageUrl(node.get("image"), url -> true)));
        }
    }

    private static Integer totalTimeMin(JsonNode recipe) {
        Integer total = minutes(recipe.get("totalTime"));
        if (total != null && total > 0) {
            return total;
        }
        Integer prep = minutes(recipe.get("prepTime"));
        Integer cook = minutes(recipe.get("cookTime"));
        int sum = (prep == null ? 0 : prep) + (cook == null ? 0 : cook);
        return sum > 0 ? sum : null;
    }

    private static Integer minutes(JsonNode node) {
        String value = text(node);
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Math.toIntExact(Duration.parse(value.trim()).toMinutes());
        } catch (DateTimeParseException | ArithmeticException e) {
            return null;
        }
    }

    private static Integer servings(JsonNode node) {
        for (JsonNode value : asArray(node)) {
            if (value.isNumber()) {
                return value.asInt() > 0 ? value.asInt() : null;
            }
            BigDecimal number = firstNumber(text(value));
            if (number != null && number.signum() > 0) {
                return number.intValue();
            }
        }
        return null;
    }

    private static String imageUrl(JsonNode node, Predicate<String> accept) {
        for (JsonNode value : asArray(node)) {
            String url = value.isTextual() ? value.asText() : text(value.has("url") ? value.get("url") : value.get("contentUrl"));
            if (url != null && !url.isBlank() && accept.test(url.trim())) {
                return url.trim();
            }
        }
        return null;
    }

    private static String keywords(JsonNode node) {
        List<String> values = texts(node);
        return values.isEmpty() ? null : String.join(", ", values);
    }

    private static List<String> texts(JsonNode node) {
        List<String> result = new ArrayList<>();
        for (JsonNode value : asArray(node)) {
            String text = text(value);
            if (text != null && !text.isBlank()) {
                result.add(text);
            }
        }
        return result;
    }

    private static Iterable<JsonNode> asArray(JsonNode node) {
        if (node == null || node.isNull()) {
            return List.of();
        }
        return node.isArray() ? node : List.of(node);
    }

    private static String text(JsonNode node) {
        if (node == null || node.isNull() || node.isContainerNode()) {
            return null;
        }
        return clean(node.asText());
    }

    /** Unescapes HTML entities and strips tags; keeps line breaks of plain-text instructions. */
    private static String clean(String raw) {
        String withBreaks = raw.replace("\r", "");
        StringBuilder sb = new StringBuilder();
        for (String line : withBreaks.split("\n", -1)) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(Jsoup.parse(line).text().replace(' ', ' ').trim());
        }
        return sb.toString().trim();
    }

    private static BigDecimal firstNumber(String text) {
        if (text == null) {
            return null;
        }
        Matcher m = FIRST_NUMBER.matcher(text);
        return m.find() ? new BigDecimal(m.group(1).replace(',', '.')) : null;
    }
}
