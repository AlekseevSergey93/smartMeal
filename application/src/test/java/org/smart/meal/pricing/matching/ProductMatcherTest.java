package org.smart.meal.pricing.matching;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.smart.meal.catalog.IngredientNameMatch;
import org.smart.meal.catalog.IngredientNameMatcher;
import org.smart.meal.catalog.IngredientRef;
import org.smart.meal.i18n.AppLocale;
import org.smart.meal.pricing.MatchStatus;
import org.smart.meal.pricing.matching.ProductMatcher.Candidate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ProductMatcherTest {

    private static final UUID BEETROOT = UUID.randomUUID();
    private static final UUID KEFIR = UUID.randomUUID();
    private static final double THRESHOLD = 0.8;

    /** Dictionary stub: cleaned text → match; records the queries. */
    private final List<String> queries = new ArrayList<>();
    private final Map<String, IngredientNameMatch> dictionary = Map.of(
            "Steamed Beetroot", new IngredientNameMatch(new IngredientRef(BEETROOT, "beetroot", "Beetroot"), 0.5),
            "Beetroot", new IngredientNameMatch(new IngredientRef(BEETROOT, "beetroot", "Beetroot"), 1.0));
    private final IngredientNameMatcher names = (text, locale) -> {
        queries.add(locale + ":" + text);
        return Optional.ofNullable(dictionary.get(text));
    };
    private final ProductMatcher matcher = new ProductMatcher(names, THRESHOLD);

    @ParameterizedTest(name = "{0} / {1} -> {2}")
    @CsvSource(delimiter = '|', nullValues = "null", textBlock = """
            Halvatzis Steamed Beetroot 500g             | Halvatzis Makedoniki | Steamed Beetroot
            Alambra Kefir 1.5% Fat 500ml                | Alambra              | Kefir Fat
            KEO Beer Tins 330ml X8                      | Keo                  | Beer Tins
            Philippos Free Range Eggs X6 63-73 Large    | Philippos            | Free Range Eggs Large
            Carlsberg Beer Tins 8x330ml                 | null                 | Carlsberg Beer Tins
            Lotus Biscoff Cream150g                     | null                 | Lotus Biscoff Cream
            Cheese Whiz210g                             | null                 | Cheese Whiz
            Barilla Fusilli No98 500g                   | null                 | Barilla Fusilli
            Charalambides Fresh Milk Light, 1,5% Fat, 1L| null                 | Charalambides Fresh Milk Light Fat
            """)
    void cleansBrandPackAndNumbers(String name, String brand, String expected) {
        assertThat(ProductMatcher.clean(name, brand)).isEqualTo(expected);
    }

    @Test
    void ruleConfidenceIsTheCoverageOfTheCleanedName() {
        Optional<Candidate> candidate = matcher.byRules("Halvatzis Steamed Beetroot 500g", "Halvatzis Makedoniki",
                AppLocale.EN);

        assertThat(candidate).contains(new Candidate(BEETROOT, 0.5));
        assertThat(queries).containsExactly("EN:Steamed Beetroot");
        assertThat(matcher.sure(candidate)).isFalse();
        assertThat(matcher.sure(matcher.byRules("Beetroot 1kg", null, AppLocale.EN))).isTrue();
    }

    @Test
    void vealTenderloinRequiresARawMeatDepartment() {
        assertThat(GroceryRules.compatible("veal_tenderloin", "Veal Fillet", "Fresh Meat / Veal")).isTrue();
        assertThat(GroceryRules.compatible("veal_tenderloin", "Veal Fillet", "Meat / Ready meals")).isFalse();
        assertThat(GroceryRules.compatible("veal_tenderloin", "Veal Fillet", "Cold Cuts")).isFalse();
    }

    @Test
    void nothingToMatchAfterCleaning() {
        assertThat(matcher.byRules("500g", null, AppLocale.EN)).isEmpty();
        assertThat(queries).isEmpty();
    }

    @Test
    void sureRuleMatchIsAccepted() {
        assertThat(matcher.decide(Optional.of(new Candidate(BEETROOT, 1.0)), Optional.empty()))
                .isEqualTo(new MatchDecision(BEETROOT, 1.0, MatchStatus.AUTO));
    }

    @Test
    void moreConfidentClassifierWins() {
        MatchDecision decision = matcher.decide(Optional.of(new Candidate(BEETROOT, 0.5)),
                Optional.of(new Candidate(KEFIR, 0.9)));

        assertThat(decision).isEqualTo(new MatchDecision(KEFIR, 0.9, MatchStatus.AUTO));
    }

    @Test
    void uncertainBestCandidateGoesToModeration() {
        MatchDecision decision = matcher.decide(Optional.of(new Candidate(BEETROOT, 0.5)),
                Optional.of(new Candidate(KEFIR, 0.4)));

        assertThat(decision).isEqualTo(new MatchDecision(BEETROOT, 0.5, MatchStatus.PENDING));
    }

    @Test
    void ruleWinsATie() {
        assertThat(matcher.decide(Optional.of(new Candidate(BEETROOT, 0.6)), Optional.of(new Candidate(KEFIR, 0.6))))
                .extracting(MatchDecision::ingredientId).isEqualTo(BEETROOT);
    }

    @Test
    void noCandidateGoesToModerationWithoutSuggestion() {
        assertThat(matcher.decide(Optional.empty(), Optional.empty()))
                .isEqualTo(new MatchDecision(null, 0.0, MatchStatus.PENDING));
    }

    @Test
    void confidenceExactlyAtTheThresholdIsAuto() {
        assertThat(matcher.decide(Optional.empty(), Optional.of(new Candidate(KEFIR, THRESHOLD))).status())
                .isEqualTo(MatchStatus.AUTO);
    }
}
