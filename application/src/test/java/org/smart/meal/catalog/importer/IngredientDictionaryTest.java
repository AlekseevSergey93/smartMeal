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
 * similar word form ("водка" ~ "вода") or mixed dried and fresh forms. Weights of units from V19 are checked on
 * whole eda.ru lines: parsing, matching and conversion to grams.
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
    void everyNameAndAliasMatchesItsOwnIngredient() {
        assertThat(ingredients).as("V3 and V18 are applied").hasSizeGreaterThan(300);
        List<String> conflicts = new ArrayList<>();
        for (Ingredient ingredient : ingredients) {
            List<IngredientAlias> terms = new ArrayList<>(ingredient.getAliases());
            ingredient.getNames().forEach((locale, name) -> terms.add(new IngredientAlias(locale, name)));
            for (IngredientAlias term : terms) {
                String matched = matcher.match(term.getAlias(), AppLocale.fromCode(term.getLocale()))
                        .map(Ingredient::getCode).orElse(null);
                if (!ingredient.getCode().equals(matched)) {
                    conflicts.add(term.getLocale() + ":" + term.getAlias() + " of " + ingredient.getCode()
                            + " -> " + matched);
                }
            }
        }
        assertThat(conflicts).as("a name or alias shared by two ingredients or captured by a longer term").isEmpty();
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

    @ParameterizedTest(name = "{0} -> {1}, {2} g")
    @CsvSource(delimiter = '|', textBlock = """
            Чеснок, 2 головки                          | garlic        | 90
            Чеснок, 2 зубчика                          | garlic        | 10
            Репчатый лук, 1 головка                    | onion         | 110
            Цветная капуста, 1 головка                 | cauliflower   | 600
            Сельдерей, 2 стебля                        | celery        | 80
            Зеленый лук, 1 стебель                     | green_onion   | 15
            Консервированная фасоль, 1 банка           | beans         | 240
            Консервированный тунец в собственном соку, 1 банка | tuna_canned | 150
            Лавровый лист, 3 штуки                     | dried_herbs   | 0.6
            Палочки корицы, 2 штуки                    | cinnamon      | 6
            Французский багет, 1 штука                 | bread         | 80
            Французский багет, 6 кусков                | bread         | 180
            Сок лайма, 30 мл                           | lime          | 30
            Цедра лайма, 1 чайная ложка                | lime          | 2
            Тертый сыр, 2 столовые ложки               | cheese_hard   | 12
            Рубленая петрушка, 1 столовая ложка        | parsley       | 3.75
            Сливочное масло, 1 кусок                   | butter        | 20
            """)
    void convertsEdaRuUnitsToGrams(String line, String expectedCode, String expectedGrams) {
        ParsedIngredientLine parsed = new IngredientLineParser().parse(line, AppLocale.RU);
        Ingredient ingredient = matcher.match(parsed.name(), AppLocale.RU).orElseThrow();

        assertThat(ingredient.getCode()).isEqualTo(expectedCode);
        assertThat(UnitConverter.toGrams(parsed.quantity(), parsed.unit(), ingredient))
                .hasValueSatisfying(grams -> assertThat(grams).isEqualByComparingTo(expectedGrams));
    }

    @Test
    void wrongNutrientsAreClearedForRefetchAndTvorogIsManual() {
        Ingredient sausage = byCode("sausage");
        assertThat(sausage.nutritionPer100g()).as("backfat values are cleared").isEmpty();
        assertThat(sausage.getFdcId()).isEqualTo("172968");
        assertThat(sausage.nutrientsEditableByImport()).isTrue();

        Ingredient tvorog = byCode("cottage_cheese");
        assertThat(tvorog.nutrientsEditableByImport()).isFalse();
        assertThat(tvorog.nutritionPer100g()).hasValueSatisfying(
                facts -> assertThat(facts.kcal()).isEqualByComparingTo("121"));
    }

    private static Ingredient byCode(String code) {
        return ingredients.stream().filter(i -> i.getCode().equals(code)).findFirst().orElseThrow();
    }

    private static String code(String name) {
        return matcher.match(name, AppLocale.RU).map(Ingredient::getCode).orElse(null);
    }

    private static Collection<Allergen> allergens(String name) {
        return matcher.match(name, AppLocale.RU).orElseThrow().getAllergens();
    }
}
