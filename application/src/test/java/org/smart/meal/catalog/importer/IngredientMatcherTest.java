package org.smart.meal.catalog.importer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.smart.meal.catalog.BaseUnit;
import org.smart.meal.catalog.domain.Ingredient;
import org.smart.meal.catalog.IngredientCategory;
import org.smart.meal.i18n.AppLocale;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class IngredientMatcherTest {

    private final IngredientMatcher matcher = new IngredientMatcher(List.of(
            ingredient("onion", "Onion", "Репчатый лук", "лук|репчатый лук", "onion|onions"),
            ingredient("red_onion", "Red onion", "Красный лук", "красный лук", "red onion"),
            ingredient("cucumber", "Cucumber", "Огурец", "огурец|огурцы", "cucumber"),
            ingredient("tuna_canned", "Canned tuna", "Консервированный тунец", "тунец|тунец в собственном соку", "tuna"),
            ingredient("feta", "Feta", "Фета", "брынза|сербская брынза", "feta"),
            ingredient("cheese_hard", "Hard cheese", "Твердый сыр", "сыр|пармезан", "cheese|parmesan cheese"),
            ingredient("cream_cheese", "Cream cheese", "Сливочный сыр", "сливочный сыр", "cream cheese"),
            ingredient("olive_oil", "Olive oil", "Оливковое масло", "оливковое масло", "olive oil"),
            ingredient("olives", "Olives", "Оливки", "маслины|оливки", "olives"),
            ingredient("butter", "Butter", "Сливочное масло", "сливочное масло", "butter|salted butter"),
            ingredient("salt", "Salt", "Соль", "соль", "salt"),
            ingredient("black_pepper", "Black pepper", "Черный перец", "перец|черный перец", "pepper|black pepper"),
            ingredient("bell_pepper", "Bell pepper", "Сладкий перец", "болгарский перец", "bell pepper"),
            ingredient("egg", "Egg", "Яйцо", "яйца|яйцо", "egg|eggs"),
            ingredient("semolina", "Semolina", "Манная крупа", "манка", "semolina"),
            ingredient("chicken", "Chicken", "Курица", "курица", "chicken"),
            ingredient("minced_beef", "Ground beef", "Говяжий фарш", "фарш", "ground beef")));

    @Test
    void equalMatchesAreIndependentOfDictionaryOrder() {
        Ingredient kiwi = ingredient("kiwi", "Kiwi", "Киви", "киви", "kiwi");
        Ingredient jelly = ingredient("jelly_mix", "Jelly", "Желе", "желе", "jelly");
        for (var order : List.of(List.of(kiwi, jelly), List.of(jelly, kiwi))) {
            assertThat(new IngredientMatcher(order).match("Желе из киви", AppLocale.RU)).contains(jelly);
        }
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource(textBlock = """
            Огурцы,                                      cucumber
            Красный лук,                                 red_onion
            Лук репчатый,                                onion
            Консервированный тунец в собственном соку,   tuna_canned
            Сербская брынза,                             feta
            Сыр твердый,                                 cheese_hard
            Сливочный сыр,                               cream_cheese
            Оливковое масло,                             olive_oil
            Маслины без косточек,                        olives
            Сливочное масло,                             butter
            Болгарский перец,                            bell_pepper
            Перец черный молотый,                        black_pepper
            Яйца куриные,                                egg
            Соль,                                        salt
            """)
    void matchesRussianNames(String name, String expectedCode) {
        assertThat(matcher.match(name, AppLocale.RU)).map(Ingredient::getCode).contains(expectedCode);
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource(textBlock = """
            large eggs,                     egg
            onions,                         onion
            'red onion, chopped',           red_onion
            'butter, melted',               butter
            salted butter,                  butter
            freshly grated parmesan cheese, cheese_hard
            green bell pepper,              bell_pepper
            """)
    void matchesEnglishNames(String name, String expectedCode) {
        assertThat(matcher.match(name, AppLocale.EN)).map(Ingredient::getCode).contains(expectedCode);
    }

    @Test
    void unknownNameIsNotMatched() {
        assertThat(matcher.match("Загадочная трава", AppLocale.RU)).isEmpty();
        assertThat(matcher.match("Соус", AppLocale.RU)).as("short common prefix is not a word form").isEmpty();
    }

    @Test
    void doesNotConfuseWordsWithAShortCommonPrefix() {
        // regressions found on real eda.ru data
        assertThat(matcher.match("Манго", AppLocale.RU)).as("манго != манка").isEmpty();
        assertThat(matcher.match("Масло для фритюра", AppLocale.RU)).as("масло != маслины").isEmpty();
        assertThat(matcher.match("Куриный фарш", AppLocale.RU)).map(Ingredient::getCode)
                .as("only the exact word 'фарш' matches, 'куриный' is not a form of 'курица'").contains("minced_beef");
    }

    @Test
    void matchesOnlyTermsOfTheLineLocale() {
        assertThat(matcher.match("eggs", AppLocale.RU)).isEmpty();
    }

    @Test
    void coverageIsTheShareOfTheNameCoveredByTheMatchedTerm() {
        assertThat(matcher.matchWithCoverage("Cucumber", AppLocale.EN))
                .hasValueSatisfying(m -> {
                    assertThat(m.ingredient().getCode()).isEqualTo("cucumber");
                    assertThat(m.coverage()).isEqualTo(1.0);
                });
        // a similar word form ("onions" ~ "onion") is only half a word: crude stemming also gives "peach" ~ "peas"
        assertThat(matcher.matchWithCoverage("red onions", AppLocale.EN))
                .hasValueSatisfying(m -> {
                    assertThat(m.ingredient().getCode()).isEqualTo("red_onion");
                    assertThat(m.coverage()).isEqualTo(0.75);
                });
        assertThat(matcher.matchWithCoverage("cucumbers", AppLocale.EN))
                .hasValueSatisfying(m -> assertThat(m.coverage()).isEqualTo(0.5));
        // "fresh" is not covered by "cucumber"
        assertThat(matcher.matchWithCoverage("fresh cucumber", AppLocale.EN))
                .hasValueSatisfying(m -> assertThat(m.coverage()).isEqualTo(0.5));
        // stop words and pack words in parentheses do not count
        assertThat(matcher.matchWithCoverage("cream cheese (light) with chives", AppLocale.EN))
                .hasValueSatisfying(m -> {
                    assertThat(m.ingredient().getCode()).isEqualTo("cream_cheese");
                    assertThat(m.coverage()).isCloseTo(2.0 / 3, org.assertj.core.data.Offset.offset(1e-9));
                });
        assertThat(matcher.matchWithCoverage("napkins", AppLocale.EN)).isEmpty();
    }

    private static Ingredient ingredient(String code, String en, String ru, String ruAliases, String enAliases) {
        Ingredient ingredient = new Ingredient(code, IngredientCategory.OTHER, BaseUnit.G)
                .withName(AppLocale.EN, en)
                .withName(AppLocale.RU, ru);
        for (String alias : ruAliases.split("\\|")) {
            ingredient.withAlias(AppLocale.RU, alias);
        }
        for (String alias : enAliases.split("\\|")) {
            ingredient.withAlias(AppLocale.EN, alias);
        }
        return ingredient;
    }
}
