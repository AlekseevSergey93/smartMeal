package org.smart.meal.catalog.importer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.smart.meal.TestcontainersConfiguration;
import org.smart.meal.catalog.Allergen;
import org.smart.meal.catalog.domain.Ingredient;
import org.smart.meal.catalog.domain.IngredientAlias;
import org.smart.meal.catalog.enrichment.RecipeRecalculator;
import org.smart.meal.i18n.AppLocale;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Regression tests of {@link IngredientMatcher} on the real dictionary of migrations V3 and V18
 * (docs/ingredient-dictionary.md): names of eda.ru recipes that matched nothing, matched a wrong ingredient by a
 * similar word form ("водка" ~ "вода") or mixed dried and fresh forms.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class IngredientDictionaryTest {

    private static IngredientMatcher matcher;
    private static Collection<Ingredient> ingredients;

    @Autowired
    void loadDictionary(RecipeRecalculator recalculator) {
        if (matcher == null) {
            ingredients = recalculator.loadIngredients().values();
            matcher = new IngredientMatcher(ingredients);
        }
    }

    @Test
    void everyAliasMatchesItsOwnIngredient() {
        assertThat(ingredients).as("V3 and V18 are applied").hasSizeGreaterThan(300);
        List<String> conflicts = new ArrayList<>();
        for (Ingredient ingredient : ingredients) {
            for (IngredientAlias alias : ingredient.getAliases()) {
                String matched = matcher.match(alias.getAlias(), AppLocale.fromCode(alias.getLocale()))
                        .map(Ingredient::getCode).orElse(null);
                if (!ingredient.getCode().equals(matched)) {
                    conflicts.add(alias.getLocale() + ":" + alias.getAlias() + " of " + ingredient.getCode()
                            + " -> " + matched);
                }
            }
        }
        assertThat(conflicts).as("an alias shared by two ingredients or captured by a longer term").isEmpty();
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource(textBlock = """
            Зелень,                         fresh_herbs
            Рукола,                         lettuce
            Коньяк,                         brandy
            Лед,                            ice
            Тмин,                           caraway
            Зира,                           cumin
            Альбумин,                       egg_white_powder
            Крабовые палочки,               crab_sticks
            Слоёное тесто,                  puff_pastry
            Бездрожжевое слоеное тесто,     puff_pastry
            Ликер «Амаретто»,               amaretto
            Кокосовое масло,                coconut_oil
            Манго,                          mango
            """)
    void matchesNewAliases(String name, String expectedCode) {
        assertThat(code(name)).isEqualTo(expectedCode);
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource(textBlock = """
            Водка,                          vodka
            Ванильная водка,                vodka
            Вода,                           water
            Сливы,                          plum
            Сливки,                         cream
            Сало,                           lard
            Салат,                          lettuce
            Карп,                           white_fish
            Карри,                          ground_spices
            Манка,                          semolina
            Маслины,                        olives
            Масло для фритюра,              vegetable_oil
            Карбонат аммония,               baking_powder
            Карбонад,                       pork
            """)
    void doesNotConfuseSimilarWordForms(String name, String expectedCode) {
        assertThat(code(name)).isEqualTo(expectedCode);
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource(textBlock = """
            Печенье,                        cookies
            Овсяное печенье,                cookies
            Печень,                         beef_liver
            Утиная печень,                  chicken_liver
            Печень трески,                  cod_liver
            Печень минтая,                  cod_liver
            Мясо печеной курицы,            chicken
            """)
    void tellsLiverFromCookies(String name, String expectedCode) {
        assertThat(code(name)).isEqualTo(expectedCode);
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource(textBlock = """
            Чеснок,                         garlic
            Молотый сушёный чеснок,         ground_spices
            Тимьян,                         dried_herbs
            Свежий тимьян,                  fresh_herbs
            Помидоры,                       tomato
            Вяленые помидоры,               sun_dried_tomatoes
            Молоко,                         milk
            Сгущённое молоко,               condensed_milk
            Миндальное молоко,              almond_milk
            """)
    void tellsDriedAndProcessedFromFreshForms(String name, String expectedCode) {
        assertThat(code(name)).isEqualTo(expectedCode);
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource(textBlock = """
            Паста,                          pasta
            Лапша,                          pasta
            Рисовая лапша,                  rice_noodles
            Рисовая вермишель,              rice_noodles
            Мисо-паста,                     miso
            Ванильная паста,                vanilla
            Шоколадная паста,               chocolate_spread
            Мука,                           flour
            Рисовая мука,                   gluten_free_flour
            Зеленый перец чили,             chili_pepper
            """)
    void specificTermWinsOverGeneric(String name, String expectedCode) {
        assertThat(code(name)).isEqualTo(expectedCode);
    }

    @Test
    void genericWordsStayUnmatched() {
        assertThat(matcher.match("Мясо", AppLocale.RU)).as("too generic to be an ingredient").isEmpty();
    }

    @Test
    void englishAliasMovedToTheSpecificIngredient() {
        assertThat(matcher.match("coconut oil", AppLocale.EN)).map(Ingredient::getCode).contains("coconut_oil");
        assertThat(matcher.match("vegetable oil", AppLocale.EN)).map(Ingredient::getCode).contains("vegetable_oil");
    }

    @Test
    void correctedMatchesCarryTheRightAllergens() {
        assertThat(allergens("Рисовая лапша")).doesNotContain(Allergen.GLUTEN);
        assertThat(allergens("Рисовая мука")).doesNotContain(Allergen.GLUTEN);
        assertThat(allergens("Миндальное молоко")).contains(Allergen.NUTS).doesNotContain(Allergen.LACTOSE);
        assertThat(allergens("Печень трески")).contains(Allergen.FISH);
        assertThat(allergens("Ликер «Амаретто»")).contains(Allergen.NUTS);
    }

    private static String code(String name) {
        return matcher.match(name, AppLocale.RU).map(Ingredient::getCode).orElse(null);
    }

    private static Collection<Allergen> allergens(String name) {
        return matcher.match(name, AppLocale.RU).orElseThrow().getAllergens();
    }
}
