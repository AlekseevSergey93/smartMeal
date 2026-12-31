package org.smart.meal.catalog.importer;

import org.smart.meal.catalog.domain.MeasureUnit;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Qualify an otherwise ambiguous Russian line using the initial preparation, not the finished dish. */
final class ChickpeaPreparation {
    private static final String NUT = "\\b(?:нут|(?:турецк\\w+ )?горох)(?:а|у|е|ом)?\\b";
    private static final String SOAK = "\\b(?:замоч(?:ит[ье]|им|у|ил\\w*)|замач\\w+|вымач\\w+|вымочит[ье]|размолоть)\\b";
    private static final String BOIL = "\\b(?:от|с)вар(?:ит[ье]|им|ива\\w+|ю|ил\\w*)\\b";
    private static final Pattern DRY = Pattern.compile("(?U)"
            + "\\b(?:сух|сушен)(?:ой|ого|ый) " + NUT
            + "|" + NUT + "[^.!?]{0,64}" + SOAK + "|" + SOAK + "[^.!?]{0,32}" + NUT
            + "|" + NUT + "[^.!?]{0,42}" + BOIL + "|" + BOIL + "[^.!?]{0,19}" + NUT
            + "|" + NUT + "[^.!?]{0,44}(?:\\. )?зал(?:ить|ейте|ива\\w*) [^.!?]{0,40}вод[ыоу]"
            + "|" + NUT + " (?:и [\\d/]+ ч\\. л\\. пищевой соды [^.!?]{1,60}воды?\\. оставьте замачиваться"
            + "|и \\d+ стаканов воды, доведите до кипения|на \\d+ см\\. накройте крышкой и дайте постоять)"
            + "|до разваривания нута\\b|\\bнут, измельчить его в кофемолке"
            + "|залейте горох [^.!?]{0,30}водой"
            + "|" + NUT + "[^.!?]{0,60}на ночь\\b");
    private static final Pattern CANNED = Pattern.compile("(?U)\\bконсервированн\\w* " + NUT
            + "|" + NUT + " (?:из банк|консервированн)");
    private static final Pattern COOKED = Pattern.compile("(?U)\\b(?:отварн|варен|отварен|готов|сварен|приготовлен)\\w* " + NUT);
    // Alternative preparations and a weight after draining give no unambiguous basis for the amount.
    private static final Pattern AMBIGUOUS = Pattern.compile("(?U)\\b(?:вареный или консервированный нут"
            + "|нут можно взять консервированн\\w+|откиньте на дуршлаг нут|можно взять \\d+ банку консервированного нута)\\b");

    private ChickpeaPreparation() {}

    static String name(String name, MeasureUnit unit, List<String> steps) {
        if (!"нут".equalsIgnoreCase(name)) {
            return name;
        }
        if (unit == MeasureUnit.CAN) {
            return "Консервированный нут";
        }
        String text = String.join(" ", steps).toLowerCase(Locale.ROOT).replace('ё', 'е');
        if (AMBIGUOUS.matcher(text).find()) {
            return name;
        }
        int dry = first(DRY, text);
        int canned = first(CANNED, text);
        int cooked = first(COOKED, text);
        if (dry < Math.min(canned, cooked)) {
            return "Сухой нут";
        }
        if (canned < cooked) {
            return "Консервированный нут";
        }
        return cooked == Integer.MAX_VALUE ? name : "Варёный нут";
    }

    private static int first(Pattern pattern, String text) {
        var match = pattern.matcher(text);
        return match.find() ? match.start() : Integer.MAX_VALUE;
    }
}
