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

    private static final Comparator<Map.Entry<String, Unmatched>> MOST_FREQUENT =
            Comparator.<Map.Entry<String, Unmatched>>comparingInt(e -> e.getValue().lines).reversed()
                    .thenComparing(Map.Entry::getKey);

    private int lines;
    private int matched;
    private final Map<String, Unmatched> unmatchedNames = new HashMap<>();

    /** Records the ingredient lines of one recipe; an unmatched name counts once per recipe. */
    public synchronized void recordRecipe(List<Line> recipeLines) {
        Set<String> namesInRecipe = new HashSet<>();
        for (Line line : recipeLines) {
            lines++;
            if (line.matched()) {
                matched++;
                continue;
            }
            String name = line.name().toLowerCase(Locale.ROOT);
            Unmatched unmatched = unmatchedNames.computeIfAbsent(name, n -> new Unmatched(line.originalText()));
            unmatched.lines++;
            if (namesInRecipe.add(name)) {
                unmatched.recipes++;
            }
        }
    }

    public synchronized Report report(int topUnmatched) {
        double unmatchedShare = lines == 0 ? 0 : (double) (lines - matched) / lines;
        List<Map.Entry<String, Integer>> top = unmatchedNames.entrySet().stream()
                .sorted(MOST_FREQUENT)
                .limit(topUnmatched)
                .map(e -> Map.entry(e.getKey(), e.getValue().lines))
                .toList();
        return new Report(lines, matched, unmatchedShare, top);
    }

    /**
     * Writes every unmatched name, most frequent first, as CSV (RFC 4180, UTF-8):
     * {@code name,lines,recipes,example} where {@code example} is the first original line with this name.
     */
    public synchronized void writeUnmatchedCsv(Path file) {
        try {
            if (file.getParent() != null) {
                Files.createDirectories(file.getParent());
            }
            try (Writer out = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
                out.write("name,lines,recipes,example\n");
                for (Map.Entry<String, Unmatched> e : unmatchedNames.entrySet().stream().sorted(MOST_FREQUENT).toList()) {
                    Unmatched u = e.getValue();
                    out.write(csv(e.getKey()) + ',' + u.lines + ',' + u.recipes + ',' + csv(u.example) + '\n');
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
     * @param name         ingredient name extracted from the line
     * @param originalText the line as written in the source
     * @param matched      whether the name was matched with a canonical ingredient
     */
    public record Line(String name, String originalText, boolean matched) {
    }

    private static final class Unmatched {
        private final String example;
        private int lines;
        private int recipes;

        private Unmatched(String example) {
            this.example = example;
        }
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
