package org.smart.meal.catalog.importer;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Reviewed estimates for exact recipe names. See docs/recipe-coverage.md for sources and scope. */
final class BreadPieceWeights {

    // Cutting a whole loaf into slices is normal. Serving just a slice or a glass of cubes is ambiguous.
    private static final String LOAF = "(?:багет|батон|чиабатт|хлеб)\\w*";
    private static final Pattern SMALL_LOAF = Pattern.compile(
            "(?iU)\\b(?:(?:мини[- ]?|(?:небольш|маленьк)\\w*\\s+)(?:французск\\w*\\s+)?" + LOAF
                    + "|" + LOAF + "[- ]мини|булочк\\w*)\\b");
    private static final Pattern PARTIAL_LOAF = Pattern.compile(
            "(?iU)\\b(?:(?:(?:несколько|по паре|\\d+|один|два|три|четыре)\\s+(?:ломтик\\w*|кусо\\w*)"
                    + "|по ломтику|на ломтике)\\s+"
                    + "(?:\\w+\\s+){0,5}(?:багета|батона|чиабатты|хлеба)"
                    + "|" + LOAF + "[^.!?]{0,80}получилось[^.!?]{0,25}стакан\\w*)\\b");
    private static final Pattern REMOVE_CRUMB = Pattern.compile(
            "(?iU)\\b(?:вынуть|удалить|вырезать|выньте|удалите)\\s+мякиш\\b");
    private static final Pattern USE_CRUMB = Pattern.compile("(?iU)\\bв миску с мякишем\\b");
    private static final Pattern REFILL_LOAF = Pattern.compile("(?iU)\\bзаполни(?:ть|те) половинку батона\\b");
    private static final Pattern EXPLICIT_SIZE = Pattern.compile(
            "(?iU)\\b(?:" + LOAF + "|тортиль\\w*|леп[её]шк\\w*)\\s*"
                    + "(?:\\(|весом\\s+|массой\\s+|диаметром\\s+|по\\s+)?\\d+\\s*(?:г|гр|грамм\\w*|см)\\b");

    private BreadPieceWeights() {}

    /** Null means use the ordinary ingredient/unit weight. Bounds cover the reviewed whole-loaf quantities. */
    static BigDecimal grams(String name, BigDecimal quantity, List<String> steps) {
        String label = name.toLowerCase(Locale.ROOT);
        int grams = switch (label) {
            case "французский багет" -> quantity.compareTo(BigDecimal.TWO) <= 0 ? 250 : 0;
            case "батон", "нарезной батон" -> quantity.compareTo(BigDecimal.ONE) <= 0 ? 400 : 0;
            case "чиабатта" -> quantity.compareTo(BigDecimal.ONE) <= 0 ? 230 : 0;
            case "пшеничные тортильи" -> 49;
            default -> 0;
        };
        if (grams == 0 || steps.stream().anyMatch(BreadPieceWeights::ambiguousSize)) {
            return null;
        }
        // A hollowed-out loaf still counts in full when the crumb is mixed back into the filling.
        if (steps.stream().anyMatch(REMOVE_CRUMB.asPredicate())
                && !(label.equals("нарезной батон") && steps.stream().anyMatch(USE_CRUMB.asPredicate())
                && steps.stream().anyMatch(REFILL_LOAF.asPredicate()))) {
            return null;
        }
        return BigDecimal.valueOf(grams);
    }

    private static boolean ambiguousSize(String step) {
        return SMALL_LOAF.matcher(step).find() || PARTIAL_LOAF.matcher(step).find()
                || EXPLICIT_SIZE.matcher(step).find();
    }
}
