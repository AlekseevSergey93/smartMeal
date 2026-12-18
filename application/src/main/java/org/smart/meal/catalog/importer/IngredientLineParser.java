package org.smart.meal.catalog.importer;

import org.smart.meal.catalog.domain.MeasureUnit;
import org.smart.meal.i18n.AppLocale;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses free-text ingredient lines into name, quantity and unit. Supports two layouts:
 * <ul>
 *     <li>name first, amount after the last comma (eda.ru): {@code "Сербская брынза, 40 г"},
 *     {@code "Шпинат, по вкусу"};</li>
 *     <li>amount first (English sources and generic): {@code "1 1/2 cups all-purpose flour"},
 *     {@code "1 (14.5 ounce) can diced tomatoes"}, {@code "200 г муки"}.</li>
 * </ul>
 * Quantities may be integers, decimals with dot or comma, fractions, mixed numbers, unicode
 * fractions and ranges (the average of a range is used).
 */
@Component
public class IngredientLineParser {

    private static final Map<Character, String> UNICODE_FRACTIONS = Map.of(
            '½', "1/2", '¼', "1/4", '¾', "3/4", '⅓', "1/3", '⅔', "2/3",
            '⅛', "1/8", '⅜', "3/8", '⅝', "5/8", '⅞', "7/8", '⅕', "1/5");

    private static final String NUMBER = "(?:\\d+\\s+\\d+/\\d+|\\d+/\\d+|\\d+[.,]\\d+|\\d+|\\.\\d+)";
    private static final Pattern LEADING_QUANTITY = Pattern.compile(
            "^(" + NUMBER + ")(?:\\s*(?:-|–|—|to|до)\\s*(" + NUMBER + "))?(?=\\s|$|[^\\d/.,])");
    private static final Pattern CONTAINER_SIZE = Pattern.compile(
            "^\\(\\s*(" + NUMBER + ")\\s*([^)]+?)\\s*\\)\\s*(cans?|packages?|packets?|jars?|bottles?|containers?|boxes|box|bags?)\\b",
            Pattern.CASE_INSENSITIVE);

    private static final List<String> TO_TASTE_PHRASES = List.of(
            "по вкусу", "по желанию", "на кончике ножа", "для подачи", "для жарки", "для смазывания",
            "для украшения", "для обсыпки", "to taste", "as needed", "as desired", "for garnish",
            "for frying", "for serving", "for greasing", "for dusting");

    /** Unit spellings, matched longest first, case-insensitive, with optional trailing dot. */
    private static final Map<String, MeasureUnit> UNITS = new LinkedHashMap<>();

    static {
        units(MeasureUnit.G, "г", "гр", "грамм", "грамма", "граммов", "g", "gram", "grams", "gr");
        units(MeasureUnit.KG, "кг", "килограмм", "килограмма", "килограммов", "kg", "kilogram", "kilograms");
        units(MeasureUnit.MG, "мг", "mg", "milligram", "milligrams");
        units(MeasureUnit.ML, "мл", "миллилитр", "миллилитра", "миллилитров", "ml", "milliliter", "milliliters",
                "millilitre", "millilitres");
        units(MeasureUnit.L, "л", "литр", "литра", "литров", "l", "liter", "liters", "litre", "litres");
        units(MeasureUnit.TSP, "ч. л", "ч.л", "чл", "ч. ложка", "чайная ложка", "чайные ложки", "чайной ложки",
                "чайных ложек", "tsp", "teaspoon", "teaspoons");
        units(MeasureUnit.TBSP, "ст. л", "ст.л", "стл", "ст. ложка", "столовая ложка", "столовые ложки",
                "столовой ложки", "столовых ложек", "tbsp", "tbs", "tablespoon", "tablespoons");
        units(MeasureUnit.GLASS, "стакан", "стакана", "стаканов");
        units(MeasureUnit.CUP, "cup", "cups");
        units(MeasureUnit.FL_OZ, "fl oz", "fluid ounce", "fluid ounces");
        units(MeasureUnit.OZ, "oz", "ounce", "ounces");
        units(MeasureUnit.LB, "lb", "lbs", "pound", "pounds");
        units(MeasureUnit.PIECE, "шт", "штука", "штуки", "штук", "piece", "pieces", "whole");
        units(MeasureUnit.CLOVE, "зубчик", "зубчика", "зубчиков", "clove", "cloves");
        units(MeasureUnit.SLICE, "ломтик", "ломтика", "ломтиков", "кусок", "куска", "кусков", "кусочек", "кусочка",
                "кусочков", "долька", "дольки", "долек", "slice", "slices");
        units(MeasureUnit.HEAD, "головка", "головки", "головок", "кочан", "кочана", "кочанов", "head", "heads");
        units(MeasureUnit.STALK, "стебель", "стебля", "стеблей", "stalk", "stalks");
        units(MeasureUnit.BUNCH, "пучок", "пучка", "пучков", "bunch", "bunches");
        units(MeasureUnit.SPRIG, "веточка", "веточки", "веточек", "sprig", "sprigs");
        units(MeasureUnit.PINCH, "щепотка", "щепотки", "щепоток", "дэш", "дэша", "дэшей",
                "pinch", "pinches", "dash", "dashes");
        units(MeasureUnit.CAN, "банка", "банки", "банок", "can", "cans", "jar", "jars");
        units(MeasureUnit.PACKAGE, "упаковка", "упаковки", "упаковок", "пачка", "пачки", "пачек", "пакетик",
                "пакетика", "package", "packages", "packet", "packets", "pkg");
    }

    private static final List<String> UNIT_KEYS_LONGEST_FIRST = UNITS.keySet().stream()
            .sorted(Comparator.comparingInt(String::length).reversed())
            .toList();

    private static void units(MeasureUnit unit, String... spellings) {
        for (String spelling : spellings) {
            UNITS.put(spelling, unit);
        }
    }

    public ParsedIngredientLine parse(String line, AppLocale locale) {
        String original = line == null ? "" : line.trim();
        String text = normalize(original);

        // Layout 1: "name, amount" (amount after the last comma)
        int comma = lastSeparatorComma(text);
        if (comma > 0) {
            Amount amount = parseTrailingAmount(text.substring(comma + 1).trim());
            if (amount != null) {
                String name = cleanName(text.substring(0, comma));
                return new ParsedIngredientLine(original, name, amount.quantity, amount.unit, amount.toTaste);
            }
        }

        // Layout 2: "amount unit name"
        return parseLeadingAmount(original, text);
    }

    private Amount parseTrailingAmount(String amountText) {
        String lower = amountText.toLowerCase(Locale.ROOT);
        if (lower.isEmpty()) {
            return null;
        }
        if (isToTastePhrase(lower)) {
            return new Amount(null, null, true);
        }
        Matcher m = LEADING_QUANTITY.matcher(lower);
        if (m.find()) {
            BigDecimal quantity = quantity(m.group(1), m.group(2));
            String rest = lower.substring(m.end()).trim();
            if (rest.isEmpty()) {
                return new Amount(quantity, MeasureUnit.PIECE, false);
            }
            if (isToTastePhrase(rest)) {
                // eda.ru writes "Соль, 1 по вкусу": the number carries no amount
                return new Amount(null, null, true);
            }
            UnitMatch unit = matchUnit(rest);
            // an amount with an unknown unit word keeps the quantity, but its weight cannot be derived
            return new Amount(quantity, unit == null ? null : unit.unit, false);
        }
        UnitMatch unit = matchUnit(lower);
        if (unit != null && unit.unit == MeasureUnit.PINCH && unit.rest.isEmpty()) {
            return new Amount(BigDecimal.ONE, MeasureUnit.PINCH, false);
        }
        return null;
    }

    private ParsedIngredientLine parseLeadingAmount(String original, String text) {
        String rest = text;
        boolean toTaste = false;
        String lower = rest.toLowerCase(Locale.ROOT);
        for (String phrase : TO_TASTE_PHRASES) {
            int idx = lower.indexOf(phrase);
            if (idx >= 0) {
                toTaste = true;
                rest = (rest.substring(0, idx) + rest.substring(idx + phrase.length())).trim();
                lower = rest.toLowerCase(Locale.ROOT);
            }
        }

        BigDecimal quantity = null;
        MeasureUnit unit = null;
        Matcher m = LEADING_QUANTITY.matcher(lower);
        if (m.find()) {
            quantity = quantity(m.group(1), m.group(2));
            rest = rest.substring(m.end()).trim();

            Matcher size = CONTAINER_SIZE.matcher(rest);
            UnitMatch sizeUnit = size.find() ? matchUnit(size.group(2).toLowerCase(Locale.ROOT)) : null;
            if (sizeUnit != null && sizeUnit.rest.isEmpty() && sizeUnit.unit.kind() != MeasureUnit.Kind.UNKNOWN) {
                // "1 (14.5 ounce) can tomatoes" -> 14.5 oz
                quantity = quantity.multiply(quantity(size.group(1), null));
                unit = sizeUnit.unit;
                rest = rest.substring(size.end()).trim();
            } else {
                UnitMatch match = matchUnit(rest.toLowerCase(Locale.ROOT));
                if (match != null) {
                    unit = match.unit;
                    rest = rest.substring(rest.length() - match.rest.length()).trim();
                } else {
                    unit = MeasureUnit.PIECE;
                }
            }
        } else if (!toTaste) {
            UnitMatch match = matchUnit(lower);
            if (match != null && match.unit == MeasureUnit.PINCH) {
                quantity = BigDecimal.ONE;
                unit = MeasureUnit.PINCH;
                rest = rest.substring(rest.length() - match.rest.length()).trim();
            }
        }

        String name = cleanName(rest);
        return new ParsedIngredientLine(original, name.isEmpty() ? original : name, quantity, unit, toTaste);
    }

    /** Last comma that is not a decimal separator ("Мука, 1,5 стакана" -> the first comma). */
    private static int lastSeparatorComma(String text) {
        for (int i = text.length() - 1; i > 0; i--) {
            if (text.charAt(i) == ','
                    && !(Character.isDigit(text.charAt(i - 1)) && i + 1 < text.length() && Character.isDigit(text.charAt(i + 1)))) {
                return i;
            }
        }
        return -1;
    }

    private static boolean isToTastePhrase(String lower) {
        return TO_TASTE_PHRASES.stream().anyMatch(lower::startsWith);
    }

    private static UnitMatch matchUnit(String lower) {
        for (String key : UNIT_KEYS_LONGEST_FIRST) {
            if (lower.startsWith(key)) {
                String after = lower.substring(key.length());
                if (after.startsWith(".")) {
                    after = after.substring(1);
                }
                // unit must end at a word boundary: "g" must not match "garlic"
                if (after.isEmpty() || !Character.isLetter(after.charAt(0))) {
                    return new UnitMatch(UNITS.get(key), after.replaceFirst("^[\\s.]*(of\\s+)?", "").trim());
                }
            }
        }
        return null;
    }

    private static BigDecimal quantity(String from, String to) {
        BigDecimal value = number(from);
        if (to != null) {
            value = value.add(number(to)).divide(BigDecimal.valueOf(2), 3, RoundingMode.HALF_UP);
        }
        return value.stripTrailingZeros();
    }

    private static BigDecimal number(String text) {
        String t = text.trim().replace(',', '.');
        String[] parts = t.split("\\s+");
        if (parts.length == 2) {
            return number(parts[0]).add(number(parts[1]));
        }
        int slash = t.indexOf('/');
        if (slash > 0) {
            BigDecimal numerator = new BigDecimal(t.substring(0, slash));
            BigDecimal denominator = new BigDecimal(t.substring(slash + 1));
            return numerator.divide(denominator, 3, RoundingMode.HALF_UP);
        }
        return new BigDecimal(t);
    }

    /** Replaces unicode fractions ("1½" -> "1 1/2"), non-breaking spaces and repeated whitespace. */
    static String normalize(String text) {
        StringBuilder sb = new StringBuilder(text.length() + 8);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            String fraction = UNICODE_FRACTIONS.get(c);
            if (fraction != null) {
                if (sb.length() > 0 && Character.isDigit(sb.charAt(sb.length() - 1))) {
                    sb.append(' ');
                }
                sb.append(fraction);
            } else if (c == ' ' || c == ' ' || c == ' ') {
                sb.append(' ');
            } else if (c == '⁄') {
                sb.append('/');
            } else {
                sb.append(c);
            }
        }
        return sb.toString().replaceAll("\\s+", " ").trim();
    }

    private static String cleanName(String name) {
        String result = name.replaceAll("\\([^)]*\\)", " ");
        int dash = result.indexOf(" - ");
        if (dash > 0) {
            result = result.substring(0, dash);
        }
        return result.replaceAll("\\s+", " ").replaceAll("^[\\s,;:.]+|[\\s,;:.]+$", "").trim();
    }

    private record Amount(BigDecimal quantity, MeasureUnit unit, boolean toTaste) {
    }

    private record UnitMatch(MeasureUnit unit, String rest) {
    }
}
