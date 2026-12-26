package org.smart.meal.catalog.dedup;

import org.junit.jupiter.api.Test;
import org.smart.meal.catalog.MealCategory;
import org.smart.meal.catalog.dedup.DuplicateDetector.DuplicateLink;
import org.smart.meal.catalog.dedup.DuplicateDetector.Item;
import org.smart.meal.i18n.AppLocale;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class DuplicateDetectorTest {

    private static final OffsetDateTime T0 = OffsetDateTime.parse("2026-01-01T00:00:00Z");
    private final DuplicateDetector detector = new DuplicateDetector(new DedupProperties(0.7, 0.8, 0.6));

    @Test
    void trigramSimilarityFollowsPgTrgmSemantics() {
        // word order and case do not matter, as in pg_trgm
        assertThat(TrigramSimilarity.similarity("Chicken Teriyaki", "teriyaki chicken")).isEqualTo(1.0);
        // 'word' -> {"  w"," wo","wor","ord","rd "}, 'words' -> {"  w"," wo","wor","ord","rds","ds "}: 4 / 7
        assertThat(TrigramSimilarity.similarity("word", "words")).isCloseTo(4.0 / 7, within(1e-9));
        // 'potatoes' vs 'potato': 21 common trigrams of 25 in total
        assertThat(TrigramSimilarity.similarity("Beef stew with potatoes", "Beef stew with potato"))
                .isCloseTo(21.0 / 25, within(1e-9));
        assertThat(TrigramSimilarity.similarity("Омлет с сыром!", "омлет с сыром")).isEqualTo(1.0);
        assertThat(TrigramSimilarity.similarity("", "word")).isZero();
    }

    @Test
    void linksKnownDuplicatesAcrossSourcesToTheMostCompleteRecipe() {
        Set<String> teriyaki = Set.of("chicken_thigh", "soy_sauce", "sugar", "ginger", "garlic");
        Item eda = item("Chicken teriyaki", teriyaki, "chicken_thigh", 5, 0);
        Item copy = item("Chicken Teriyaki", teriyaki, "chicken_thigh", 2, 1);
        Item thirdCopy = item("Teriyaki chicken", teriyaki, "chicken_thigh", 1, 2);

        DuplicateDetector.Result result = detector.detect(List.of(copy, thirdCopy, eda), Set.of());

        assertThat(result.duplicates()).containsExactlyInAnyOrder(
                new DuplicateLink(copy.id(), eda.id()),
                new DuplicateLink(thirdCopy.id(), eda.id()));
        assertThat(result.review()).isEmpty();
    }

    @Test
    void equallyCompleteDuplicatesKeepTheOldestRecipe() {
        Set<String> codes = Set.of("egg", "tomato", "cheese_hard");
        Item older = item("Omelette with tomatoes", codes, "egg", 3, 0);
        Item newer = item("Omelette with tomatoes", codes, "egg", 3, 10);

        assertThat(detector.detect(List.of(newer, older), Set.of()).duplicates())
                .containsExactly(new DuplicateLink(newer.id(), older.id()));
    }

    @Test
    void similarTitleWithDifferentIngredientsIsNotADuplicate() {
        Item a = item("Chicken soup", Set.of("chicken", "carrot", "onion", "potato"), "chicken", 1, 0);
        Item b = item("Chicken soup", Set.of("chicken", "rice", "lemon", "egg"), "chicken", 1, 1);

        DuplicateDetector.Result result = detector.detect(List.of(a, b), Set.of());

        assertThat(result.duplicates()).isEmpty();
        assertThat(result.review()).isEmpty();
    }

    @Test
    void borderlinePairGoesToReview() {
        // title similarity 0.84 > 0.7, but Jaccard 4/5 = 0.8 is not above 0.8
        Item a = item("Beef stew with potatoes", Set.of("beef", "potato", "carrot", "onion", "tomato_paste"), "beef", 1, 0);
        Item b = item("Beef stew with potato", Set.of("beef", "potato", "carrot", "onion"), "beef", 1, 1);

        DuplicateDetector.Result result = detector.detect(List.of(a, b), Set.of());

        assertThat(result.duplicates()).isEmpty();
        assertThat(result.review()).singleElement().satisfies(pair -> {
            assertThat(Set.of(pair.first(), pair.second())).containsExactlyInAnyOrder(a.id(), b.id());
            assertThat(pair.titleSimilarity()).isCloseTo(0.84, within(1e-9));
            assertThat(pair.ingredientSimilarity()).isEqualTo(0.8);
        });
    }

    @Test
    void recipesOfDifferentBlocksAreNotCompared() {
        Item soup = new Item(UUID.randomUUID(), MealCategory.SOUP, AppLocale.EN, Map.of(AppLocale.EN, "Chicken teriyaki"),
                Set.of("chicken_thigh", "soy_sauce"), "chicken_thigh", 1, T0);
        Item main = new Item(UUID.randomUUID(), MealCategory.MAIN, AppLocale.EN, Map.of(AppLocale.EN, "Chicken teriyaki"),
                Set.of("chicken_thigh", "soy_sauce"), "chicken_thigh", 1, T0);
        Item otherProtein = item("Chicken teriyaki", Set.of("chicken_thigh", "soy_sauce"), "salmon", 1, 0);

        assertThat(detector.detect(List.of(soup, main, otherProtein), Set.of()).duplicates()).isEmpty();
    }

    @Test
    void similarTranslationsAloneCanOnlySuggestADuplicateForSameLanguageOriginals() {
        var ingredients = Set.of("cherry", "sugar");
        Item sweet = new Item(UUID.randomUUID(), MealCategory.DRINK, AppLocale.RU,
                Map.of(AppLocale.RU, "Быстрый компот из черешни на зиму",
                        AppLocale.EN, "Quick cherry compote for winter"), ingredients, "cherry", 1, T0);
        Item sour = new Item(UUID.randomUUID(), MealCategory.DRINK, AppLocale.RU,
                Map.of(AppLocale.RU, "Вишневый компот на зиму", AppLocale.EN, "Cherry compote for winter"),
                ingredients, "cherry", 1, T0);
        var result = detector.detect(List.of(sweet, sour), Set.of());
        assertThat(result.duplicates()).isEmpty();
        assertThat(result.review()).hasSize(1);

        Item english = new Item(UUID.randomUUID(), MealCategory.DRINK, AppLocale.EN,
                Map.of(AppLocale.EN, "Cherry compote for winter"), ingredients, "cherry", 1, T0);
        assertThat(detector.detect(List.of(sour, english), Set.of()).duplicates()).hasSize(1);
    }

    @Test
    void titlesWithoutCommonLanguageAreNotCompared() {
        Item ru = new Item(UUID.randomUUID(), MealCategory.MAIN, AppLocale.RU, Map.of(AppLocale.RU, "Курица терияки"),
                Set.of("chicken_thigh", "soy_sauce"), "chicken_thigh", 1, T0);
        Item en = new Item(UUID.randomUUID(), MealCategory.MAIN, AppLocale.EN, Map.of(AppLocale.EN, "Chicken teriyaki"),
                Set.of("chicken_thigh", "soy_sauce"), "chicken_thigh", 1, T0);

        DuplicateDetector.Result result = detector.detect(List.of(ru, en), Set.of());

        assertThat(result.duplicates()).isEmpty();
        assertThat(result.review()).isEmpty();
    }

    @Test
    void highSimilarityCannotLinkDifferentNonStaplesViaAnotherRecipe() {
        var plain = item("Honey oat cookies", Set.of("oats", "flour", "honey", "egg", "butter", "sugar"),
                "flour", 2, 0);
        var salted = item("Honey oat cookies", Set.of("oats", "flour", "honey", "egg", "butter", "sugar", "salt"),
                "flour", 1, 1);
        var creamy = item("Honey oat cookies",
                Set.of("oats", "flour", "honey", "egg", "butter", "sugar", "salt", "sour_cream"), "flour", 1, 2);

        var result = detector.detect(List.of(plain, salted, creamy), Set.of("salt", "sugar"));

        assertThat(result.duplicates()).containsExactly(new DuplicateLink(salted.id(), plain.id()));
        assertThat(result.review()).hasSize(2).allMatch(pair -> pair.second().equals(creamy.id()));
    }

    @Test
    void jaccardSimilarity() {
        assertThat(DuplicateDetector.jaccard(Set.of("a", "b", "c"), Set.of("b", "c", "d"))).isEqualTo(0.5);
        assertThat(DuplicateDetector.jaccard(Set.of(), Set.of())).isZero();
    }

    private static Item item(String title, Set<String> codes, String main, int completeness, int ageMinutes) {
        return new Item(UUID.randomUUID(), MealCategory.MAIN, AppLocale.EN, Map.of(AppLocale.EN, title), codes, main, completeness,
                T0.plusMinutes(ageMinutes));
    }
}
