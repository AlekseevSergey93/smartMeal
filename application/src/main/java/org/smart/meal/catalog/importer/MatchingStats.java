package org.smart.meal.catalog.importer;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Accumulates ingredient matching results for the import report. */
public class MatchingStats {

    private int lines;
    private int matched;
    private final Map<String, Integer> unmatchedNames = new HashMap<>();

    public synchronized void record(String name, boolean isMatched) {
        lines++;
        if (isMatched) {
            matched++;
        } else {
            unmatchedNames.merge(name.toLowerCase(Locale.ROOT), 1, Integer::sum);
        }
    }

    public synchronized Report report(int topUnmatched) {
        double unmatchedShare = lines == 0 ? 0 : (double) (lines - matched) / lines;
        List<Map.Entry<String, Integer>> top = unmatchedNames.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(topUnmatched)
                .toList();
        return new Report(lines, matched, unmatchedShare, top);
    }

    /**
     * @param topUnmatched most frequent unmatched names: candidates for new ingredients or aliases
     */
    public record Report(int lines, int matched, double unmatchedShare, List<Map.Entry<String, Integer>> topUnmatched) {

        @Override
        public String toString() {
            return String.format(Locale.ROOT, "lines=%d, matched=%d, unmatched=%.1f%%, top unmatched=%s",
                    lines, matched, unmatchedShare * 100, topUnmatched);
        }
    }
}
