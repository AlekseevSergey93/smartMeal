package org.smart.meal.catalog.importer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Accumulates ingredient matching results for the import report. */
public class MatchingStats {

    private static final Comparator<Map.Entry<String, Group>> MOST_FREQUENT =
            Comparator.<Map.Entry<String, Group>>comparingInt(e -> e.getValue().lines).reversed()
                    .thenComparing(Map.Entry::getKey);

    private int lines;
    private int matched;
    private int unweighed;
    private final Map<String, Group> unmatchedNames = new HashMap<>();
    /** Matched lines without weight, keyed by {@code ingredientCode,unit}. */
    private final Map<String, Group> unweighedLines = new HashMap<>();

    /**
     * Records the ingredient lines of one recipe; an unmatched name and an unweighed ingredient-unit pair
     * count once per recipe.
     */
    public synchronized void recordRecipe(List<Line> recipeLines) {
        Set<String> unmatchedInRecipe = new HashSet<>();
        Set<String> unweighedInRecipe = new HashSet<>();
        for (Line line : recipeLines) {
            lines++;
            if (line.matched()) {
                matched++;
                if (!line.weighed()) {
                    unweighed++;
                    count(unweighedLines, csv(line.ingredientCode()) + ',' + csv(line.unit()), line, unweighedInRecipe);
                }
            } else {
                count(unmatchedNames, line.name().toLowerCase(Locale.ROOT), line, unmatchedInRecipe);
            }
        }
    }

    private static void count(Map<String, Group> groups, String key, Line line, Set<String> keysInRecipe) {
        Group group = groups.computeIfAbsent(key, k -> new Group(line.originalText()));
        group.lines++;
        if (keysInRecipe.add(key)) {
            group.recipes++;
        }
    }

    public synchronized Report report(int topUnmatched) {
        double unmatchedShare = lines == 0 ? 0 : (double) (lines - matched) / lines;
        List<Map.Entry<String, Integer>> top = unmatchedNames.entrySet().stream()
                .sorted(MOST_FREQUENT)
                .limit(topUnmatched)
                .map(e -> Map.entry(e.getKey(), e.getValue().lines))
                .toList();
        return new Report(lines, matched, unmatchedShare, unweighed, top);
    }

    /**
     * Writes every unmatched name, most frequent first, as CSV (RFC 4180, UTF-8):
     * {@code name,lines,recipes,example} where {@code example} is the first original line with this name.
     */
    public synchronized void writeUnmatchedCsv(Path file) {
        write(file, "name", unmatchedNames, true);
    }

    /**
     * Writes every matched ingredient-unit pair without weight, most frequent first, as CSV (RFC 4180, UTF-8):
     * {@code ingredient,unit,lines,recipes,example}. See {@link Line#unit()} for the unit values.
     */
    public synchronized void writeUnweighedCsv(Path file) {
        write(file, "ingredient,unit", unweighedLines, false);
    }

    private static void write(Path file, String keyHeader, Map<String, Group> groups, boolean quoteKey) {
        try {
            if (file.getParent() != null) {
                Files.createDirectories(file.getParent());
            }
            try (Writer out = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
                out.write(keyHeader + ",lines,recipes,example\n");
                for (Map.Entry<String, Group> e : groups.entrySet().stream().sorted(MOST_FREQUENT).toList()) {
                    Group g = e.getValue();
                    String key = quoteKey ? csv(e.getKey()) : e.getKey();
                    out.write(key + ',' + g.lines + ',' + g.recipes + ',' + csv(g.example) + '\n');
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot write matching report " + file, e);
        }
    }

    private static String csv(String value) {
        if (value == null) {
            return "";
        }
        boolean quote = value.indexOf(',') >= 0 || value.indexOf('"') >= 0
                || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0;
        return quote ? '"' + value.replace("\"", "\"\"") + '"' : value;
    }

    /**
     * @param name           ingredient name extracted from the line
     * @param originalText   the line as written in the source
     * @param ingredientCode code of the matched canonical ingredient; {@code null} when the line is not matched
     * @param unit           {@link org.smart.meal.catalog.domain.MeasureUnit} name, {@code UNRECOGNIZED} for an
     *                       amount with an unknown unit word, {@code NO_AMOUNT} when no amount is given
     * @param weighed        whether grams per portion were derived
     */
    public record Line(String name, String originalText, String ingredientCode, String unit, boolean weighed) {

        public static final String UNRECOGNIZED = "UNRECOGNIZED";
        public static final String NO_AMOUNT = "NO_AMOUNT";

        public boolean matched() {
            return ingredientCode != null;
        }
    }

    private static final class Group {
        private final String example;
        private int lines;
        private int recipes;

        private Group(String example) {
            this.example = example;
        }
    }

    /**
     * @param unweighed    matched lines whose weight could not be derived
     * @param topUnmatched most frequent unmatched names: candidates for new ingredients or aliases
     */
    public record Report(int lines, int matched, double unmatchedShare, int unweighed,
                         List<Map.Entry<String, Integer>> topUnmatched) {

        @Override
        public String toString() {
            return String.format(Locale.ROOT, "lines=%d, matched=%d, unmatched=%.1f%%, unweighed=%d, top unmatched=%s",
                    lines, matched, unmatchedShare * 100, unweighed, topUnmatched);
        }
    }
}
