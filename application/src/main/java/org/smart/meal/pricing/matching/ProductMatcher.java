package org.smart.meal.pricing.matching;

import org.smart.meal.catalog.IngredientNameMatcher;
import org.smart.meal.i18n.AppLocale;
import org.smart.meal.pricing.MatchStatus;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Matching of a store product with a canonical ingredient (docs/domain/pricing.md):
 * <ol>
 *     <li>an exact reviewed label in a matching department can identify the ingredient directly;</li>
 *     <li>the name is cleaned from the brand, pack sizes, numbers and percentages;</li>
 *     <li>dictionary rules (names and aliases of ingredients): confidence = share of the remaining words
 *     covered by the ingredient name ("Steamed Beetroot" → beetroot, 0.5);</li>
 *     <li>an optional classifier can suggest a stronger candidate below the threshold (currently a no-op);</li>
 *     <li>confidence ≥ threshold → {@code AUTO}, otherwise {@code PENDING}.</li>
 * </ol>
 */
public class ProductMatcher {

    // Keep product words in "Cream150g" and "Whiz210g". Leave counts, multipacks and pasta numbers intact
    // for WITH_DIGITS to remove in full (x6, 8x330ml, No73).
    private static final Pattern GLUED_SIZE = Pattern.compile(
            "(?<![\\p{L}\\d])(\\p{L}{2,})(?=\\d+(?:[.,]\\d+)?(?:kg|gr?|ml|lt?)\\b)", Pattern.CASE_INSENSITIVE);
    /** Pack sizes, counts, percentages, ranges: "500g", "X6", "1,5%", "63-73", "(80pcs)". */
    private static final Pattern WITH_DIGITS = Pattern.compile("\\S*\\d\\S*");
    private static final Pattern NOT_LETTERS = Pattern.compile("[^\\p{L}]+");
    private static final Pattern SPACES = Pattern.compile("\\s+");

    private final IngredientNameMatcher dictionary;
    private final double autoThreshold;
    private final Map<String, UUID> reviewed;

    public ProductMatcher(IngredientNameMatcher dictionary, double autoThreshold) {
        this(dictionary, autoThreshold, Map.of());
    }

    ProductMatcher(IngredientNameMatcher dictionary, double autoThreshold, Map<String, UUID> reviewed) {
        this.dictionary = dictionary;
        this.autoThreshold = autoThreshold;
        this.reviewed = Map.copyOf(reviewed);
    }

    /** Dictionary candidate for the product name. */
    public Optional<Candidate> byRules(String name, String brand, AppLocale locale) {
        return byRules(name, brand, locale, null);
    }

    Optional<Candidate> byRules(String name, String brand, AppLocale locale, String category) {
        if (locale == AppLocale.EN && category != null) {
            Optional<String> code = ReviewedProducts.lookup(name, category);
            if (code.isPresent()) {
                return code.filter(c -> GroceryRules.compatible(c, name, category))
                        .map(reviewed::get).map(id -> new Candidate(id, 1));
            }
        }
        String text = clean(name, brand);
        if (text.isEmpty()) {
            return Optional.empty();
        }
        String query = locale == AppLocale.EN ? GroceryRules.dictionaryText(text, category, name) : text;
        return dictionary.match(query, locale)
                .filter(m -> !GroceryRules.requiresReview(m.ingredient().code()))
                .filter(m -> locale != AppLocale.EN || GroceryRules.compatible(m.ingredient().code(), text, category))
                .map(m -> new Candidate(m.ingredient().id(), locale == AppLocale.EN
                        ? GroceryRules.confidence(m.ingredient().code(), text, category, m.coverage()) : m.coverage()));
    }

    /** Is the rule candidate sure enough to skip the classifier? */
    public boolean sure(Optional<Candidate> candidate) {
        return candidate.map(c -> c.confidence() >= autoThreshold).orElse(false);
    }

    /** Final decision from the rule and the classifier candidates. */
    public MatchDecision decide(Optional<Candidate> byRules, Optional<Candidate> byClassifier) {
        Optional<Candidate> best = byRules;
        if (byClassifier.isPresent()
                && (best.isEmpty() || byClassifier.get().confidence() > best.get().confidence())) {
            best = byClassifier;
        }
        return best
                .map(c -> new MatchDecision(c.ingredientId(), c.confidence(),
                        c.confidence() >= autoThreshold ? MatchStatus.AUTO : MatchStatus.PENDING))
                .orElseGet(() -> new MatchDecision(null, 0.0, MatchStatus.PENDING));
    }

    /** Product name without the brand, pack sizes, numbers and percentages — the text to match. */
    static String clean(String name, String brand) {
        String text = WITH_DIGITS.matcher(GLUED_SIZE.matcher(name).replaceAll("$1 ")).replaceAll(" ");
        if (brand != null) {
            for (String word : NOT_LETTERS.split(brand)) {
                if (!word.isEmpty()) {
                    text = Pattern.compile("(?<!\\p{L})" + Pattern.quote(word) + "(?!\\p{L})",
                            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE).matcher(text).replaceAll(" ");
                }
            }
        }
        return SPACES.matcher(NOT_LETTERS.matcher(text).replaceAll(" ")).replaceAll(" ").strip();
    }

    public record Candidate(UUID ingredientId, double confidence) {
    }
}
