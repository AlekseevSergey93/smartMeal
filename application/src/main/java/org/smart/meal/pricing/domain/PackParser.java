package org.smart.meal.pricing.domain;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pack size from a product name: {@code 500g}, {@code 1,5 kg}, {@code 1L}, {@code 750ml}, {@code 8x330ml},
 * {@code 330ml X8}, {@code X6} / {@code 6 pcs} / {@code 6 ΤΕΜΑΧΙΑ} (pieces), Greek {@code γρ}, {@code λίτρο}.
 * Kilograms and litres are normalized to grams and millilitres.
 * <p>
 * Ranges are not amounts: in "Eggs 53-63g X15" the egg weight class is skipped and the pack is 15 pieces.
 */
public final class PackParser {

    private static final int FLAGS = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
    private static final String NUMBER = "(\\d+(?:[.,]\\d+)?)";
    /** Longer alternatives first: "kg" before "g", "ltr" before "l". */
    private static final String UNIT = "(kgr|kg|κιλά|κιλό|κιλο|gr|gm|g|γραμμάρια|γρ|ml|cl|ltr|lt|l|λίτρα|λίτρο|λιτρα|λιτρο|λιτ)(?!\\p{L})";
    /** An amount not being the end of a range or a part of a decimal ("53-63g", "1.5"). */
    private static final String STANDALONE = "(?<![\\d.,\\-])";

    /** "8x330ml", "6 x 1.5L". */
    private static final Pattern MULTIPACK = Pattern.compile(
            STANDALONE + "(\\d+)\\s*[x×]\\s*" + NUMBER + "\\s*" + UNIT, FLAGS);
    private static final Pattern MEASURE = Pattern.compile(STANDALONE + NUMBER + "\\s*" + UNIT, FLAGS);
    /** "X8", "x100" — a count of items in the pack. */
    private static final Pattern COUNT = Pattern.compile("(?<![\\p{L}\\d])[x×]\\s*(\\d+)(?![\\d.,])", FLAGS);
    private static final Pattern PIECES = Pattern.compile(
            STANDALONE + "(\\d+)\\s*(pcs|pc|pieces|τεμάχια|τεμαχια|τεμ)(?!\\p{L})", FLAGS);

    private PackParser() {
    }

    public static Optional<Pack> parse(String name) {
        if (name == null || name.isBlank()) {
            return Optional.empty();
        }
        Matcher multipack = MULTIPACK.matcher(name);
        if (multipack.find()) {
            return measure(new BigDecimal(multipack.group(1)), multipack.group(2), multipack.group(3));
        }
        Optional<BigDecimal> count = count(name);
        Matcher measure = MEASURE.matcher(name);
        String amount = null;
        String unit = null;
        while (measure.find()) {
            amount = measure.group(1);
            unit = measure.group(2);
        }
        if (amount != null) {
            return measure(count.orElse(BigDecimal.ONE), amount, unit);
        }
        Matcher pieces = PIECES.matcher(name);
        if (pieces.find()) {
            return Optional.of(new Pack(new BigDecimal(pieces.group(1)), PackUnit.PCS));
        }
        return count.map(c -> new Pack(c, PackUnit.PCS));
    }

    private static Optional<BigDecimal> count(String name) {
        Matcher count = COUNT.matcher(name);
        return count.find() ? Optional.of(new BigDecimal(count.group(1))) : Optional.empty();
    }

    private static Optional<Pack> measure(BigDecimal count, String amount, String unit) {
        BigDecimal value = new BigDecimal(amount.replace(',', '.')).multiply(count);
        Pack pack = switch (unit.toLowerCase(Locale.ROOT)) {
            case "kgr", "kg", "κιλά", "κιλό", "κιλο" -> new Pack(value.multiply(BigDecimal.valueOf(1000)), PackUnit.G);
            case "gr", "gm", "g", "γραμμάρια", "γρ" -> new Pack(value, PackUnit.G);
            case "ml" -> new Pack(value, PackUnit.ML);
            case "cl" -> new Pack(value.multiply(BigDecimal.TEN), PackUnit.ML);
            default -> new Pack(value.multiply(BigDecimal.valueOf(1000)), PackUnit.ML); // l, lt, ltr, λίτρο
        };
        return Optional.of(pack);
    }
}
