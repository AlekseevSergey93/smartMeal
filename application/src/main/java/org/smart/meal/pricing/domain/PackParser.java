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
    // On these pitas Xn is the number of breads in one labelled bag, not a multipack.
    private static final Pattern PITA_BAG = Pattern.compile(
            "(?:K3 Greek Pita Bread (?:10cm X8|17cm X4) |Fitides (?:Cyprus Pitta Bread|Pitta Bread Small) X5 )"
                    + "([1-9]\\d*)g", FLAGS);
    private static final Pattern CAMPAGNA_CAN = Pattern.compile("Campagna Chick ?Peas 400\\s*gr?", FLAGS);

    private PackParser() {
    }

    /**
     * Wolt may describe the selling unit as one piece even for a labelled pack.
     * Keep the original data intact. Conflicting weights are unusable for pricing.
     */
    public static Pack forPricing(Pack stored, String woltName) {
        if (stored == null || woltName == null) {
            return stored;
        }
        String name = woltName.strip();
        if (CAMPAGNA_CAN.matcher(name).matches()) {
            // Weight of the drained solids, the same basis as the recipe unit and nutrient profile.
            if (stored.equals(Pack.of("400", PackUnit.G)) || stored.equals(Pack.of("1", PackUnit.PCS))
                    || stored.equals(Pack.of("240", PackUnit.G))) {
                return Pack.of("240", PackUnit.G);
            }
            return null;
        }
        Matcher bag = PITA_BAG.matcher(name);
        Pack label = bag.matches() ? Pack.of(bag.group(1), PackUnit.G) : parse(name).orElse(null);
        if (label == null) {
            return stored;
        }
        if (stored.unit() == PackUnit.PCS && stored.qty().equals(BigDecimal.ONE)) {
            return label;
        }
        if (stored.unit() == label.unit() && !stored.equals(label)) {
            return null;
        }
        if (stored.unit() == PackUnit.ML && label.unit() == PackUnit.G && stored.qty().equals(label.qty())) {
            return label;
        }
        return stored;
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
        // "Eggs X6 L" ends with the size class, not a six-litre volume.
        if (count.isPresent() && "L".equalsIgnoreCase(unit) && name.toLowerCase(Locale.ROOT).contains("eggs")) {
            return Optional.of(new Pack(count.get(), PackUnit.PCS));
        }
        if (amount != null) {
            return measure(count.orElse(BigDecimal.ONE), amount, unit);
        }
        Matcher pieces = PIECES.matcher(name);
        if (pieces.find()) {
            return Optional.of(new BigDecimal(pieces.group(1))).filter(n -> n.signum() > 0)
                    .map(n -> new Pack(n, PackUnit.PCS));
        }
        return count.map(c -> new Pack(c, PackUnit.PCS));
    }

    private static Optional<BigDecimal> count(String name) {
        Matcher count = COUNT.matcher(name);
        return count.find() ? Optional.of(new BigDecimal(count.group(1))).filter(n -> n.signum() > 0) : Optional.empty();
    }

    private static Optional<Pack> measure(BigDecimal count, String amount, String unit) {
        BigDecimal value = new BigDecimal(amount.replace(',', '.')).multiply(count);
        if (value.signum() <= 0) {
            return Optional.empty();
        }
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
