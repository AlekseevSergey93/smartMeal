package org.smart.meal.pricing.matching;

import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Reviewed English shelf names. These aliases never participate in parsing recipe text. */
final class ReviewedProducts {

    private enum Department {
        PRODUCE("fruit|vegetable|produce|herbs|greens|veggies|mushrooms|onions|salads|berries|fresh for christmas"),
        FROZEN("frozen|freezer|vegetables|berries"),
        DAIRY("dairy|milk|yogurt|yoghurt|butter|cheese|cream|chilled|refrigerated|eggs"),
        BAKING("baking|bakery|flour|sugar|pantry|cupboard|bread|cereals"),
        PITA("bakery|bread|cupboard|cyprus traditional"),
        TAHINI("tahini|spread|bio|cyprus traditional"),
        DRY_PULSES("legume|pulse|beans|lentils"),
        CANNED_PULSES("canned|tinned"),
        COOKED_PULSES("vegetable|pulse"),
        GRAIN("pasta|rice|grain|legume|pulse|pantry|cupboard|cereal|noodle|asian|eastern european|lentils|flour"),
        GROATS("grain|legume|cereal|rice|eastern europe"),
        BISCUITS("biscuit|cookie|baking|eastern europe|italian gourmet sweets"),
        ADJIKA("sauce|eastern europe"),
        BROTH("frozen|brothe-él"),
        GAME("small game|fresh meat|frozen meat|^frozen$"),
        OILS("oil|organic|bio|pantry|health food"),
        CURRY("sauce|paste|asian|indian|condiment"),
        SPICE("spice|herb|seasoning|pepper|salt|baking|pantry|cupboard"),
        PANTRY("pantry|cupboard|canned|tins|tinned|preserves|stock|broth|bouillon|paste|sauce|oil|vinegar|"
                + "condiment|mustard|asian|dressing|olive|pickle|noodle|vegan|organic|bio|pasta|far east"),
        NUTS("nuts|seeds|dried fruit|baking|pantry|cupboard"),
        FISH("fish|seafood|sea food|frozen"),
        MEAT("pork|lamb|beef|chicken|meat|poultry|butcher|^frozen(?: +food products)?$"),
        DELI("cold cuts|deli|bacon|ham|sausage"),
        DRINKS("juice|water|beverage|drink"),
        SPREAD("honey|jam|spread|cupboard|pantry|breakfast|organic|syrup|sweeteners"),
        CHOCOLATE("chocolat|confectionery|sweets");

        private final Pattern pattern;

        Department(String pattern) {
            this.pattern = Pattern.compile(pattern, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        }
    }

    private record Review(Department department, String code) {}

    // Both "200g + 40g Free" and "200 g + 40 g Free" leave the same label after removing sizes.
    private static final Pattern UNIT = Pattern.compile("(?: (?:kg|gr|g|ml|l|lt|pcs|pc|x))+(?= free$|$)");
    private static final Map<String, Review> NAMES = load();
    private static final Set<String> CODES = NAMES.values().stream().map(Review::code).collect(Collectors.toUnmodifiableSet());

    private ReviewedProducts() {}

    static Set<String> codes() {
        return CODES;
    }

    static Optional<String> lookup(String name, String category) {
        Review review = NAMES.get(normalize(name));
        return review != null && review.department().pattern.matcher(category.strip()).find()
                ? Optional.of(review.code()) : Optional.empty();
    }

    private static String normalize(String name) {
        // Keep brand words. Only the complete label, ignoring sizes and punctuation, is reviewed.
        return UNIT.matcher(ProductMatcher.clean(name, null).toLowerCase(Locale.ROOT)).replaceFirst("");
    }

    private static Map<String, Review> load() {
        Map<String, Review> names = new HashMap<>();
        try {
            String text = new ClassPathResource("reviewed-products.tsv").getContentAsString(StandardCharsets.UTF_8);
            for (String line : text.lines().skip(1).toList()) {
                String[] fields = line.split("\\t", -1);
                if (fields.length != 3 || fields[1].isBlank()) {
                    throw new IllegalStateException("Invalid reviewed-products.tsv row: " + line);
                }
                Review review = new Review(Department.valueOf(fields[0]), fields[1]);
                for (String name : fields[2].split("\\|", -1)) {
                    if (name.isBlank() || !normalize(name).equals(name) || names.putIfAbsent(name, review) != null) {
                        throw new IllegalStateException("Invalid or duplicate reviewed name: " + name);
                    }
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return Map.copyOf(names);
    }
}
