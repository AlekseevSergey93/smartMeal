package org.smart.meal.catalog.dedup;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Trigram similarity with the semantics of PostgreSQL {@code pg_trgm.similarity()}: words are
 * lower-cased, padded with two spaces in front and one at the end, similarity is
 * |common trigrams| / |all trigrams|. Implemented in Java so the dedup algorithm is a pure function
 * that can be tested without a database.
 */
public final class TrigramSimilarity {

    private TrigramSimilarity() {
    }

    public static double similarity(String a, String b) {
        Set<String> ta = trigrams(a);
        Set<String> tb = trigrams(b);
        if (ta.isEmpty() || tb.isEmpty()) {
            return 0;
        }
        Set<String> common = new HashSet<>(ta);
        common.retainAll(tb);
        int union = ta.size() + tb.size() - common.size();
        return (double) common.size() / union;
    }

    static Set<String> trigrams(String text) {
        Set<String> result = new HashSet<>();
        if (text == null) {
            return result;
        }
        for (String word : text.toLowerCase(Locale.ROOT).replace('ё', 'е').split("[^\\p{L}\\p{N}]+")) {
            if (word.isEmpty()) {
                continue;
            }
            String padded = "  " + word + " ";
            for (int i = 0; i + 3 <= padded.length(); i++) {
                result.add(padded.substring(i, i + 3));
            }
        }
        return result;
    }
}
