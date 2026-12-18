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
                unmatched("Зелень", "Зелень, 1 пучок"),
                unmatched("зелень", "Зелень, по вкусу"),
                new MatchingStats.Line("Лук", "Лук, 1 штука", "onion", "PIECE", true)));
        stats.recordRecipe(List.of(unmatched("Зелень", "Зелень, 20 г")));

        MatchingStats.Report report = stats.report(10);

        assertThat(report.lines()).isEqualTo(4);
        assertThat(report.matched()).isEqualTo(1);
        assertThat(report.topUnmatched()).containsExactly(Map.entry("зелень", 3));
    }

    @Test
    void writesAllUnmatchedNamesAsCsvMostFrequentFirst() throws IOException {
        MatchingStats stats = new MatchingStats();
        stats.recordRecipe(List.of(
                unmatched("Соус \"Табаско\"", "Соус \"Табаско\", 1 ч. л."),
                unmatched("Лисички", "Лисички, 200 г")));
        stats.recordRecipe(List.of(unmatched("Лисички", "Лисички, 300 г")));
        Path file = dir.resolve("nested/report.csv");

        stats.writeUnmatchedCsv(file);

        assertThat(Files.readAllLines(file, StandardCharsets.UTF_8)).containsExactly(
                "name,lines,recipes,example",
                "лисички,2,2,\"Лисички, 200 г\"",
                "\"соус \"\"табаско\"\"\",1,1,\"Соус \"\"Табаско\"\", 1 ч. л.\"");
    }

    @Test
    void writesMatchedLinesWithoutWeightGroupedByIngredientAndUnit() throws IOException {
        MatchingStats stats = new MatchingStats();
        stats.recordRecipe(List.of(
                new MatchingStats.Line("Лук", "Лук, 1 головка", "onion", MatchingStats.Line.UNRECOGNIZED, false),
                new MatchingStats.Line("Красный лук", "Красный лук, 2 головки", "onion", MatchingStats.Line.UNRECOGNIZED, false),
                new MatchingStats.Line("Фасоль", "Фасоль, 1 банка", "beans", "CAN", false),
                new MatchingStats.Line("Лук", "Лук, 100 г", "onion", "G", true),
                unmatched("Лисички", "Лисички, 1 банка")));
        stats.recordRecipe(List.of(
                new MatchingStats.Line("Лук", "Лук, 3 головки", "onion", MatchingStats.Line.UNRECOGNIZED, false)));
        Path file = dir.resolve("unweighed.csv");

        stats.writeUnweighedCsv(file);

        assertThat(stats.report(10).unweighed()).isEqualTo(4);
        assertThat(Files.readAllLines(file, StandardCharsets.UTF_8)).containsExactly(
                "ingredient,unit,lines,recipes,example",
                "onion,UNRECOGNIZED,3,2,\"Лук, 1 головка\"",
                "beans,CAN,1,1,\"Фасоль, 1 банка\"");
    }

    private static MatchingStats.Line unmatched(String name, String originalText) {
        return new MatchingStats.Line(name, originalText, null, null, false);
    }
}
