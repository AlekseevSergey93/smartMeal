package org.smart.meal.catalog.importer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class MatchingStatsTest {

    @TempDir
    Path dir;

    @Test
    void countsUnmatchedLinesAndRecipesSeparately() {
        MatchingStats stats = new MatchingStats();
        stats.recordRecipe(List.of(
                new MatchingStats.Line("Зелень", "Зелень, 1 пучок", false),
                new MatchingStats.Line("зелень", "Зелень, по вкусу", false),
                new MatchingStats.Line("Лук", "Лук, 1 штука", true)));
        stats.recordRecipe(List.of(new MatchingStats.Line("Зелень", "Зелень, 20 г", false)));

        MatchingStats.Report report = stats.report(10);

        assertThat(report.lines()).isEqualTo(4);
        assertThat(report.matched()).isEqualTo(1);
        assertThat(report.topUnmatched()).containsExactly(Map.entry("зелень", 3));
    }

    @Test
    void writesAllUnmatchedNamesAsCsvMostFrequentFirst() throws IOException {
        MatchingStats stats = new MatchingStats();
        stats.recordRecipe(List.of(
                new MatchingStats.Line("Соус \"Табаско\"", "Соус \"Табаско\", 1 ч. л.", false),
                new MatchingStats.Line("Лисички", "Лисички, 200 г", false)));
        stats.recordRecipe(List.of(new MatchingStats.Line("Лисички", "Лисички, 300 г", false)));
        Path file = dir.resolve("nested/report.csv");

        stats.writeUnmatchedCsv(file);

        assertThat(Files.readAllLines(file, StandardCharsets.UTF_8)).containsExactly(
                "name,lines,recipes,example",
                "лисички,2,2,\"Лисички, 200 г\"",
                "\"соус \"\"табаско\"\"\",1,1,\"Соус \"\"Табаско\"\", 1 ч. л.\"");
    }
}
