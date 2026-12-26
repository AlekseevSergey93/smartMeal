package org.smart.meal.catalog.importer;

import org.smart.meal.catalog.domain.MeasureUnit;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reviewed Russian recipe measures. No changes to store units or package weights. See docs/recipe-coverage.md. */
final class RecipeUnitWeights {

    private static final Pattern OTHER_FLOUR_MEASURE = Pattern.compile(
            "(?iU)\\b(?:\\d+\\s*(?:г|гр\\.?|грамм\\w*)\\s+(?:пшеничной )?муки"
                    + "|стакан\\w* муки\\s*\\([\\d–— -]+\\s*(?:г|гр|грамм\\w*)|стакан с горкой)\\b");
    private static final Pattern GLASS_VOLUME = Pattern.compile(
            "(?iU)\\b(?:стакан\\w* муки\\s*\\((?:по )?|стакан\\s*\\((?=\\d+\\s*мл\\) муки\\b)"
                    + "|объ[её]м стакана\\s*[—–=-]?\\s*)(\\d+)\\s*мл\\b");
    private static final Pattern BUTTER_AMOUNT = Pattern.compile(
            "(?iU)\\b(?:с горкой сливочн\\w+ масл\\w+|сливочн\\w+ масл\\w+ с горкой"
                    + "|\\d+\\s*(?:г|гр\\.?|грамм\\w*)\\s+сливочного масла)\\b");
    private static final Pattern MASS_IN_STEP = Pattern.compile("(?iU)\\b\\d+\\s*(?:г|гр|грамм\\w*|кг)\\b|граммов\\w+\\b");
    private static final Pattern FILLET_200 = Pattern.compile("(?iU)\\bдвухсотграммов\\w* филе (?:лосося|с[её]мги)\\b");
    private static final Pattern STEAK_200 = Pattern.compile(
            "(?iU)\\bстейк\\w* (?:свежей )?(?:с[её]мги(?: или лосося)?|лосося) по 200\\s*г\\b");

    private RecipeUnitWeights() {}

    /** Null leaves the existing dictionary conversion in force. Upper bounds cover the reviewed batches. */
    static BigDecimal grams(ParsedIngredientLine line, String code, int servings, List<String> steps) {
        return switch (code) {
            case "bread" -> line.unit() == MeasureUnit.PIECE
                    ? BreadPieceWeights.grams(line.name(), line.quantity(), steps) : null;
            case "flour" -> flourGlass(line, steps);
            case "butter" -> butterSpoon(line, steps);
            case "salmon" -> line.unit() == MeasureUnit.PIECE
                    && line.quantity().compareTo(BigDecimal.valueOf(servings)) == 0 ? salmonPortion(line.name(), steps) : null;
            default -> null;
        };
    }

    private static BigDecimal flourGlass(ParsedIngredientLine line, List<String> steps) {
        if (line.unit() != MeasureUnit.GLASS || !line.name().equalsIgnoreCase("Пшеничная мука")
                || line.quantity().compareTo(BigDecimal.valueOf(12)) > 0 || mentions(steps, OTHER_FLOUR_MEASURE)) {
            return null;
        }
        String volume = null;
        for (String step : steps) {
            Matcher match = GLASS_VOLUME.matcher(step);
            while (match.find()) {
                if (volume != null && !volume.equals(match.group(1))) {
                    return null;
                }
                volume = match.group(1);
            }
        }
        return switch (volume) {
            case null -> BigDecimal.valueOf(130);
            case "200" -> BigDecimal.valueOf(130);
            case "250" -> BigDecimal.valueOf(160);
            default -> null;
        };
    }

    private static BigDecimal butterSpoon(ParsedIngredientLine line, List<String> steps) {
        if (line.unit() != MeasureUnit.TBSP || !line.name().equalsIgnoreCase("Сливочное масло")
                || line.quantity().compareTo(BigDecimal.valueOf(18)) > 0 || mentions(steps, BUTTER_AMOUNT)) {
            return null;
        }
        return new BigDecimal("14.2");
    }

    private static BigDecimal salmonPortion(String name, List<String> steps) {
        // A single fillet shared by several diners may be a whole side. Only one piece per serving reaches here.
        return switch (name.toLowerCase(Locale.ROOT).replace('ё', 'е')) {
            case "филе лосося", "филе семги" -> fishWeight(steps, FILLET_200, 140);
            case "стейк из лосося", "стейк из семги" -> fishWeight(steps, STEAK_200, 150);
            default -> null;
        };
    }

    private static BigDecimal fishWeight(List<String> steps, Pattern explicitWeight, int estimate) {
        if (mentions(steps, explicitWeight)) {
            return BigDecimal.valueOf(200);
        }
        return mentions(steps, MASS_IN_STEP) ? null : BigDecimal.valueOf(estimate);
    }

    private static boolean mentions(List<String> steps, Pattern pattern) {
        return steps.stream().anyMatch(step -> pattern.matcher(step).find());
    }
}
