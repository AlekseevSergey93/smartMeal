package org.smart.meal.catalog.importer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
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
 * Regression tests of {@link IngredientMatcher} on the real dictionary through V24
 * (docs/ingredient-dictionary.md): names of eda.ru recipes that matched nothing, matched a wrong ingredient by a
 * similar word form ("водка" ~ "вода") or mixed dried and fresh forms. Weights of units from V19 and V21 are checked
 * on whole eda.ru lines: parsing, matching and conversion to grams.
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
        assertThat(ingredients).as("dictionary through V24").hasSizeGreaterThanOrEqualTo(357);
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
            Масло канолы,                   vegetable_oil
            Цикорий,                        lettuce
            Сухой вермут,                   fortified_wine
            Кокос,                          coconut
            Соевые бобы,                    soybeans
            Бобы фава,                      fava_beans
            Ростки бамбука,                 bamboo_shoots
            Личи,                           lychee
            Халва,                          halva
            Конфеты,                        candy
            Миндальная эссенция,            flavoring
            Итальянская салатная заправка,  salad_dressing
            Ньокки,                         gnocchi
            Соус болоньезе,                 pasta_sauce
            Соус маринара,                  pasta_sauce
            Апельсиновый маринад,           jam
            Лимонник,                       lemongrass
            Порошок пекин,                  pectin
            Соус донгу,                     soy_sauce
            Мясо,                           beef
            Жир,                            lard
            Копчености,                     bacon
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
            Сливки 10%-ные,                 cream_10
            Сливки 20%-ные,                 cream_20
            Сливки 33%-ные,                 cream
            Сливки 35%-ные,                 cream
            Сыр рикотта,                    ricotta
            Сливочный сыр,                  cream_cheese
            Желатин в пластинах,            gelatin
            Желе для торта,                 jelly_mix
            Желе из киви,                   jelly_mix
            Корень фенхеля с зеленью,       fennel
            Чатни из манго,                 jam
            Джем из чили,                   jam
            Соус Calve «Сырный Цезарь»,     caesar_dressing
            Соус из жёлтой фасоли,          soy_sauce
            Острый соевый соус,             soy_sauce
            Сухарики со вкусом копченого лосося, breadcrumbs
            Смесь специй для аджики,        ground_spices
            Кешью-паста,                    almonds
            Перец черри,                    bell_pepper
            Красные помидоры черри,         cherry_tomato
            Говяжий фарш,                   minced_beef
            Куриный фарш,                   minced_chicken
            Бараний фарш,                   minced_lamb
            Телячий фарш,                   minced_veal
            Фарш из индейки,                minced_turkey
            Фарш из трески,                 white_fish
            Утиные ножки,                   duck
            Сало,                           lard
            Салат,                          lettuce
            Карп,                           white_fish
            Карри,                          ground_spices
            Манка,                          semolina
            Маслины,                        olives
            Масло для фритюра,              vegetable_oil
            Карбонат аммония,               baking_powder
            Карбонад,                       pork
            Хала,                           bread
            Глазной мускул,                 beef
            Свиная котлета на кости,        pork
            Молотый цикорий,                instant_coffee
            Пиментон,                       paprika
            Корень кинзы (кориандра),       cilantro
            Консервированный перец халапеньо, chili_pepper
            Сироп со вкусом пряника,        sugar_syrup
            Мясо ягненка,                   lamb
            Маринад для мяса,               water
            Рыбий жир,                      white_fish
            Жир почечный,                   tallow
            Лимонный сироп,                 sugar_syrup
            Лимонный мармелад,              jam
            Лимонно-перечная смесь,         ground_spices
            Кроличья печень,                chicken_liver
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
            Листья тмина,                   fresh_herbs
            Персиковый нектар,              fruit_juice
            Сушеные бананы,                 dried_fruit
            Очищенные жареные семечки тыквы, pumpkin_seeds
            Маслины в оливковом масле,      olives
            Ростки фасоли,                  bean_sprouts
            Маринованный перец,             bell_pepper
            Соевый фарш,                    soy_meat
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

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"Фрукты", "Шашлык", "Маринад", "Мясные продукты"})
    void genericWordsStayUnmatched(String name) {
        assertThat(matcher.match(name, AppLocale.RU)).as("too generic to be an ingredient").isEmpty();
    }

    @Test
    void ravioliAreNotClassifiedAsTheirFilling() {
        assertThat(matcher.match("Равиоли «Pasta Fresca» с белыми грибами и рикоттой", AppLocale.RU)).isEmpty();
        assertThat(matcher.match("Ravioli with ricotta", AppLocale.EN)).isEmpty();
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
        assertThat(allergens("Соевые бобы")).contains(Allergen.SOY);
        assertThat(allergens("Халва")).contains(Allergen.SESAME);
        assertThat(allergens("Ньокки")).contains(Allergen.GLUTEN);
        assertThat(allergens("Рыбий жир")).contains(Allergen.FISH);
        assertThat(allergens("Фарш палтуса")).contains(Allergen.FISH);
        assertThat(allergens("Перепелиное яйцо")).contains(Allergen.EGGS);
        assertThat(allergens("Сливки 10%-ные")).contains(Allergen.LACTOSE);
        assertThat(allergens("Сливки 20%-ные")).contains(Allergen.LACTOSE);
        assertThat(allergens("Сыр рикотта")).contains(Allergen.LACTOSE);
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
            Мякоть арбуза, 1 стакан                    | watermelon    | 126
            Консервированные абрикосы, 1 банка         | apricot       | 240
            Цедра грейпфрута, 1 столовая ложка         | grapefruit    | 6
            Темное пиво, 1 банка                       | beer          | 500
            Шафран, 2 стебля                           | saffron       | 0.1
            Личи, 12 штук                              | lychee        | 120
            Говяжьи почки, 2 штуки                     | beef_offal    | 1000
            Консервированные ростки бамбука, 12 штук   | bamboo_shoots | 300
            Кроличья печень, 1 штука                   | chicken_liver | 40
            Вишневый компот, 1 банка                   | fruit_juice   | 1000
            Куриный бульон, 2 штуки                    | broth         | 20
            Детское сливочное пюре, 1 банка            | apple         | 100
            Перепелиное яйцо, 6 штук                   | quail_egg     | 54
            Куриное яйцо, 2 штуки                      | egg           | 100
            Помидоры черри, 10 штук                    | cherry_tomato | 170
            Помидоры, 2 штуки                          | tomato        | 240
            Куриные крылья, 4 штуки                    | chicken_wing  | 196
            Куриные ножки, 2 штуки                     | chicken_drumstick | 146
            Куриная голень, 2 штуки                    | chicken_drumstick | 146
            Куриные окорочка, 2 штуки                  | chicken_leg   | 334
            Курица, 1 штука                            | chicken       | 1500
            Желатин, 2 столовые ложки                  | gelatin       | 14
            Желатин в пластинах, 2 штуки               | gelatin       | 5
            Томатная паста, 2 столовые ложки           | tomato_paste  | 32
            Сыр рикотта, 1 стакан                      | ricotta       | 205
            """)
    void convertsEdaRuUnitsToGrams(String line, String expectedCode, String expectedGrams) {
        ParsedIngredientLine parsed = new IngredientLineParser().parse(line, AppLocale.RU);
        Ingredient ingredient = matcher.match(parsed.name(), AppLocale.RU).orElseThrow();

        assertThat(ingredient.getCode()).isEqualTo(expectedCode);
        assertThat(UnitConverter.toGrams(parsed.quantity(), parsed.unit(), ingredient))
                .hasValueSatisfying(grams -> assertThat(grams).isEqualByComparingTo(expectedGrams));
    }

    @Test
    void wrongNutrientsAreReplacedManuallyAndTvorogIsManual() {
        Ingredient sausage = byCode("sausage");
        assertThat(sausage.nutritionPer100g()).as("backfat values cleared by V19 are filled manually by V22")
                .hasValueSatisfying(facts -> assertThat(facts.kcal()).isEqualByComparingTo("290"));
        assertThat(sausage.getFdcId()).isEqualTo("172968");
        assertThat(sausage.nutrientsEditableByImport()).isFalse();

        Ingredient tvorog = byCode("cottage_cheese");
        assertThat(tvorog.nutrientsEditableByImport()).isFalse();
        assertThat(tvorog.nutritionPer100g()).hasValueSatisfying(
                facts -> assertThat(facts.kcal()).isEqualByComparingTo("121"));
    }

    @Test
    void labelNutrientsAreManualAndCheckedFdcRecordsArePinned() {
        Ingredient gnocchi = byCode("gnocchi");
        assertThat(gnocchi.nutrientsEditableByImport()).isFalse();
        assertThat(gnocchi.nutritionPer100g()).hasValueSatisfying(
                facts -> assertThat(facts.kcal()).isEqualByComparingTo("159"));
        assertThat(byCode("pasta_sauce").nutrientsEditableByImport()).isFalse();
        assertThat(byCode("salad_dressing").getFdcId()).as("Italian dressing, regular").isEqualTo("171019");
        assertThat(byCode("salad_dressing").nutrientsEditableByImport()).isFalse();
    }

    @ParameterizedTest
    @CsvSource(textBlock = """
            minced_beef,  171796, 215
            sweet_potato, 168482, 86
            tomato_paste, 170459, 82
            gelatin,      169599, 335
            jelly_mix,    168775, 381
            quail_egg,    172191, 158
            ricotta,      170851, 150
            cream_10,           , 118
            cream_20,           , 203
            halloumi,           , 325
            """)
    void correctedProfilesAreAvailableWithoutCallingFdc(String code, String fdcId, String kcal) {
        Ingredient ingredient = byCode(code);
        assertThat(ingredient.getFdcId()).isEqualTo(fdcId);
        assertThat(ingredient.nutrientsEditableByImport()).isEqualTo(fdcId != null);
        assertThat(ingredient.nutritionPer100g()).hasValueSatisfying(
                facts -> assertThat(facts.kcal()).isEqualByComparingTo(kcal));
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
