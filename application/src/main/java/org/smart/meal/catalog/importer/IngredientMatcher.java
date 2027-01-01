package org.smart.meal.catalog.importer;

import org.smart.meal.catalog.domain.Ingredient;
import org.smart.meal.catalog.domain.IngredientAlias;
import org.smart.meal.i18n.AppLocale;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Dictionary-based matching of ingredient names from recipes with canonical ingredients
 * (temporary implementation until the LLM classifier of phase 7).
 * <p>
 * A term (name or alias) matches when every word of the term matches a different word of the line.
 * Words match when equal or when they share a long common prefix, which covers Russian word forms
 * ("огурцы" ~ "огурец") and English plurals. Among matching terms the most specific wins: more words,
 * then more exactly equal words, then the longer term ("красный лук" beats "лук").
 */
public class IngredientMatcher {

    private static final Set<String> STOP_WORDS = Set.of(
            "и", "в", "с", "со", "для", "на", "из", "по", "или", "а", "к",
            "and", "or", "of", "the", "for", "a", "an", "to", "in", "with");

    private static final double SIMILAR_WORD_WEIGHT = 0.5;

    private final Map<String, List<Term>> termsByLocale = new HashMap<>();
    private final Map<String, Ingredient> exact = new HashMap<>();

    public IngredientMatcher(Collection<Ingredient> ingredients) {
        // The first tied term wins. UUIDs and repository iteration order vary across installations.
        for (Ingredient ingredient : ingredients.stream().sorted(Comparator.comparing(Ingredient::getCode)).toList()) {
            ingredient.getNames().forEach((locale, name) -> add(ingredient, locale, name));
            for (IngredientAlias alias : ingredient.getAliases()) {
                add(ingredient, alias.getLocale(), alias.getAlias());
            }
        }
    }

    private void add(Ingredient ingredient, String locale, String text) {
        List<String> words = words(text);
        if (words.isEmpty()) {
            return;
        }
        termsByLocale.computeIfAbsent(locale, l -> new ArrayList<>())
                .add(new Term(ingredient, words, String.join(" ", words).length()));
        exact.putIfAbsent(locale + ':' + String.join(" ", words), ingredient);
    }

    public Optional<Ingredient> match(String name, AppLocale locale) {
        return matchWithCoverage(name, locale).map(Match::ingredient);
    }

    /**
     * Like {@link #match}, with the share of the significant words of {@code name} covered by the matched
     * term (1 for an exact match of the whole name). A word matched only by a similar form counts as half a
     * word: the crude stemming is right for "tomatoes" ~ "tomato", but also gives "peach" ~ "peas".
     */
    public Optional<Match> matchWithCoverage(String name, AppLocale locale) {
        List<String> lineWords = words(name);
        if (lineWords.isEmpty()) {
            return Optional.empty();
        }
        Ingredient exactMatch = exact.get(locale.code() + ':' + String.join(" ", lineWords));
        if (exactMatch != null) {
            return Optional.of(new Match(exactMatch, 1.0));
        }
        return bestTerm(lineWords, locale).map(found -> new Match(found.term().ingredient(),
                (found.exactWords() + SIMILAR_WORD_WEIGHT * (found.term().words().size() - found.exactWords()))
                        / lineWords.size()));
    }

    private Optional<TermMatch> bestTerm(List<String> lineWords, AppLocale locale) {
        Term best = null;
        int bestExact = -1;
        // A filling alone cannot represent filled pasta. Matching only "ricotta" would hide the dough.
        String first = lineWords.getFirst();
        boolean ravioli = first.equals("равиоли") || first.equals("ravioli");
        for (Term term : termsByLocale.getOrDefault(locale.code(), List.of())) {
            if (term.words.size() > lineWords.size() || (ravioli && !term.words.contains(first))) {
                continue;
            }
            // A dry-wine bottle must never be inferred from a longer phrase (vinegar, sauce, sparkling
            // or non-alcoholic wine) or a similar word form. Word order may vary.
            if (term.ingredient.getCode().equals("wine_white_dry") || term.ingredient.getCode().equals("wine_red_dry")) {
                if (lineWords.size() != term.words.size() || !lineWords.containsAll(term.words)) continue;
            }
            int exactWords = matchTerm(term.words, lineWords);
            if (exactWords < 0) {
                continue;
            }
            if (best == null || isBetter(term, exactWords, best, bestExact)) {
                best = term;
                bestExact = exactWords;
            }
        }
        return best == null ? Optional.empty() : Optional.of(new TermMatch(best, bestExact));
    }

    private record TermMatch(Term term, int exactWords) {
    }

    public record Match(Ingredient ingredient, double coverage) {
    }

    private static boolean isBetter(Term term, int exactWords, Term best, int bestExact) {
        if (term.words.size() != best.words.size()) {
            return term.words.size() > best.words.size();
        }
        if (exactWords != bestExact) {
            return exactWords > bestExact;
        }
        return term.length > best.length;
    }

    /** Number of exactly equal words when every term word matches a distinct line word, otherwise -1. */
    private static int matchTerm(List<String> termWords, List<String> lineWords) {
        boolean[] used = new boolean[lineWords.size()];
        int exactWords = 0;
        for (String termWord : termWords) {
            int found = -1;
            boolean foundExact = false;
            for (int i = 0; i < lineWords.size(); i++) {
                if (used[i]) {
                    continue;
                }
                String lineWord = lineWords.get(i);
                if (lineWord.equals(termWord)) {
                    found = i;
                    foundExact = true;
                    break;
                }
                if (found < 0 && similarWordForms(termWord, lineWord)) {
                    found = i;
                }
            }
            if (found < 0) {
                return -1;
            }
            used[found] = true;
            if (foundExact) {
                exactWords++;
            }
        }
        return exactWords;
    }

    /**
     * Crude stemming: words of the same lemma usually differ only in the last 2 letters
     * ("огурцы"/"огурец", "помидоры"/"помидор", "tomatoes"/"tomato"). A 3-letter common prefix is
     * only enough for short words ("яйцо"/"яйца"), otherwise "манго" would match "манка" and
     * "масло" would match "маслины".
     */
    static boolean similarWordForms(String a, String b) {
        int prefix = 0;
        int max = Math.min(a.length(), b.length());
        while (prefix < max && a.charAt(prefix) == b.charAt(prefix)) {
            prefix++;
        }
        int longest = Math.max(a.length(), b.length());
        int shortest = Math.min(a.length(), b.length());
        return prefix >= 3 && prefix >= longest - 2 && (prefix >= 4 || shortest <= 4);
    }

    static List<String> words(String text) {
        String normalized = text.toLowerCase(Locale.ROOT)
                .replace('ё', 'е')
                .replaceAll("\\([^)]*\\)", " ")
                .replaceAll("[^\\p{L}\\p{N}%]+", " ")
                .trim();
        if (normalized.isEmpty()) {
            return List.of();
        }
        return Arrays.stream(normalized.split(" "))
                .filter(w -> w.length() > 1 && !STOP_WORDS.contains(w))
                .toList();
    }

    private record Term(Ingredient ingredient, List<String> words, int length) {
    }
}
