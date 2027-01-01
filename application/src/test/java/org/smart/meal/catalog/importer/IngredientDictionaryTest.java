package org.smart.meal.catalog.importer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.smart.meal.TestcontainersConfiguration;
import org.smart.meal.catalog.Allergen;
import org.smart.meal.catalog.MealCategory;
import org.smart.meal.catalog.domain.Diet;
import org.smart.meal.catalog.domain.Ingredient;
import org.smart.meal.catalog.domain.IngredientAlias;
import org.smart.meal.catalog.domain.MeasureUnit;
import org.smart.meal.catalog.enrichment.RecipeNutritionCalculator;
import org.smart.meal.catalog.enrichment.RecipeRecalculator;
import org.smart.meal.i18n.AppLocale;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Regression tests of {@link IngredientMatcher} on the real dictionary through V35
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
        assertThat(ingredients).as("dictionary through V34").hasSizeGreaterThanOrEqualTo(412);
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
            Белое сухое вино,               wine_white_dry
            Сухое красное вино,             wine_red_dry
            Белое сладкое вино,             wine_white_sweet
            Белое полусухое вино,           wine_white_semi_dry
            Белое сухое игристое вино,      wine_sparkling
            Красный винный соус,            wine_sauce
            Сельдь в красном винном соусе,  herring_wine_sauce
            Безалкогольный сидр,            cider_alcohol_free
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
            Итальянская салатная заправка,  italian_dressing
            Грибной бульон,                 mushroom_broth
            Рыбный бульон,                  fish_broth
            Рыбные кости,                   fish_bones
            Харисса,                        harissa
            Аджика,                         adjika
            Печенье савоярди,               savoiardi
            Песочное печенье,               shortbread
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
            Сливки 22%-ные,                 cream_22
            Сливки 23%-ные,                 cream_23
            Гхи,                            ghee
            Горубша горячего копчения,      hot_smoked_pink_salmon
            Горбуша горячего копчения,      hot_smoked_pink_salmon
            Горбуша холодного копчения,     salmon
            Тунец,                          tuna_canned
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
            Телячья вырезка,                veal_tenderloin
            Говяжья вырезка,                beef
            Вырезка,                        beef
            Телятина,                       beef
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
            Овсяное печенье,                oat_cookies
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

    @ParameterizedTest(name = "{0}, {1} servings -> {3} g per serving")
    @CsvSource(delimiter = '|', textBlock = """
            Французский багет, 1 штука        | 12 | Багет нарезать на 12 ломтиков.             | 20.83
            Французский багет, 1/3 штуки      |  2 | Нарезать хлеб.                            | 41.63
            Французский багет, 0.333333333333333 штук | 2 | Нарезать хлеб.                      | 41.67
            Батон, 0.5 штуки                  |  4 | Нарезать батон на небольшие кусочки.       | 50
            Нарезной батон, 1 штука           |  8 | Нарезать кубиками.                         | 50
            Чиабатта, 1 штука                 |  4 | Разрезать чиабатту пополам.                | 57.50
            Пшеничные тортильи, 6 штук        |  3 | Разогреть лепешки.                         | 98
            Французский багет, 160 г          |  4 | Подсушить в духовке.                       | 40
            Французский багет, 2 ломтика      |  3 | Обжарить.                                 | 20
            Французский багет, 12 штук        |  4 | Обжарить кусочки багета.                   | 240
            Нарезной батон, 4 штуки           |  2 | Поджарить ломтики.                         | 160
            Чиабатта, 2 штуки                 |  2 | Разрезать вдоль.                           | 80
            Хлеб, 1 штука                     |  2 | Нарезать.                                 | 40
            """)
    void preservesSourceAndShoppingIngredientWhenWeighingBread(String line, int servings, String step,
                                                                String expectedGrams) {
        assertRecipeMeasure(line, servings, step, "bread", expectedGrams);
    }

    @ParameterizedTest(name = "{0}, {1} servings -> {4} g per serving")
    @CsvSource(delimiter = '|', textBlock = """
            Пшеничная мука, 1 стакан      | 4 | Насыпьте муку в тарелку.                  | flour  | 32.5
            Пшеничная мука, 0.5 стаканов  | 3 | Объём стакана — 250 мл.                    | flour  | 26.67
            Пшеничная мука, 3 стакана     | 6 | Взять 3 стакана муки (по 250 мл).          | flour  | 80
            Пшеничная мука, 1 стакан      | 4 | Добавить стакан (250 мл) муки.             | flour  | 40
            Пшеничная мука, 1 стакан      | 4 | Добавить стакан (250 мл) молока.           | flour  | 32.5
            Пшеничная мука, 1 стакан      | 4 | Добавить стакан муки (200–250 г).          | flour  | 26.5
            Пшеничная мука, 1 стакан      | 4 | Добавить 200 г муки.                       | flour  | 26.5
            Пшеничная мука, 2 стакана     | 4 | Объем стакана 180 мл.                      | flour  | 53
            Пшеничная мука, 30 стаканов   | 2 | Перемешать.                               | flour  | 1590
            Ржаная мука, 1 стакан         | 4 | Перемешать.                               | flour  | 26.5
            Пшеничная мука, 2 столовые ложки | 1 | Смешать.                                | flour  | 15.9
            Пшеничная мука, 100 г         | 4 | Объем стакана 250 мл.                      | flour  | 25
            Сливочное масло, 10 столовых ложек | 4 | Растопите масло.                     | butter | 35.5
            Сливочное масло, 1 столовая ложка | 1 | Добавить ложку с горкой сливочного масла. | butter | 13.67
            Сливочное масло, 70 столовых ложек | 6 | Обжарить.                             | butter | 159.43
            Топленое масло, 1 столовая ложка | 1 | Растопить.                              | ghee   | 12.8
            Гхи, 100 г                         | 4 | Нагреть.                              | ghee   | 25
            Сливки 22%-ные, 200 мл             | 4 | Влить.                                | cream_22 | 50
            Сливки 23%-ные, 1 стакан           | 2 | Влить.                                | cream_23 | 100
            Горубша горячего копчения, 300 г   | 6 | Разобрать на волокна.                 | hot_smoked_pink_salmon | 50
            Оливковое масло, 1 столовая ложка | 1 | Перемешать.                            | olive_oil | 13.65
            Растительное масло, 8 столовых ложек | 4 | Жарить.                            | vegetable_oil | 27.6
            Филе лосося, 4 штуки          | 4 | Запечь в духовке при 200 градусах.         | salmon | 140
            Филе лосося, 4 штуки          | 4 | Взять 4 двухсотграммовых филе лосося.      | salmon | 200
            Стейк из сёмги, 2 штуки       | 2 | Обжарить.                                 | salmon | 150
            Стейк из семги, 4 штуки       | 4 | Взять 4 стейка свежей семги или лосося по 200 г. | salmon | 200
            Стейк из лосося, 2 штуки      | 2 | Стейки по 240 г.                           | salmon | 300
            Филе лосося, 1 штука          | 4 | Разрезать на порционные куски.             | salmon | 75
            Филе лосося, 400 штук         | 10 | Смешать.                                 | salmon | 12000
            Филе лосося, 2 куска          | 2 | Обжарить.                                 | salmon | 100
            Филе лосося, 250 г            | 4 | Сварить.                                  | salmon | 62.5
            Форель, 1 штука               | 1 | Запечь.                                   | salmon | 300
            """)
    void recipeMeasuresKeepOriginalLineAndCode(String line, int servings, String step, String code, String grams) {
        assertRecipeMeasure(line, servings, step, code, grams);
    }

    private static void assertRecipeMeasure(String line, int servings, String step, String code, String grams) {
        var parsed = new ParsedRecipe("Блюдо", null, null, servings, 10, List.of("Основные блюда"),
                List.of(), null, null, List.of(line), List.of(new ParsedRecipe.Step(step, null)));
        var content = new RecipeContentFactory(new IngredientLineParser())
                .create(parsed, AppLocale.RU, matcher, new MatchingStats(), null);
        var item = content.ingredients().getFirst();
        assertThat(item.getIngredientId()).isEqualTo(byCode(code).getId());
        assertThat(item.getOriginalText()).isEqualTo(line);
        assertThat(item.getGramsPerPortion()).isEqualByComparingTo(grams);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            Пита, 2 штуки                | 4 | Разогреть.                                     | pita             | 40
            Тахини, 1 чайная ложка       | 2 | Добавить тахини.                               | tahini           | 2.5
            Кунжутная паста, 30 мл       | 2 | Добавить пасту.                                | tahini           | 15
            Нутовая мука, 1 стакан       | 2 | Просеять.                                      | chickpea_flour   | 38.3
            Нут, 250 г                   | 4 | Нут вымыть и замочить на ночь. Варёный нут.    | chickpeas_dry    | 62.5
            Нут, 1 стакан                | 2 | Отварить нут.                                  | chickpeas_dry    | 83.3
            Нут, 1 банка                 | 2 | Слить воду.                                    | chickpeas_canned | 120
            Нут, 100 г                   | 1 | Консервированный нут промыть.                 | chickpeas_canned | 100
            Нут, 100 г                   | 1 | Варёный нут залить водой.                     | chickpeas_cooked | 100
            Нут, 100 г                   | 1 | Замочить фасоль на 10 минут. Добавить нут.    | chickpeas        | 100
            Нут, 100 г                   | 1 | Добавьте варёный или консервированный нут.     | chickpeas        | 100
            Консервированный нут, 100 г  | 1 | Замочить нут.                                 | chickpeas_canned | 100
            """)
    void distinguishesPreparationAndKeepsSourceLine(String line, int count, String step, String code, String grams) {
        assertRecipeMeasure(line, count, step, code, grams);
    }

    @Test
    void correctedVolumesKeepOriginalUnitsAndRequireBothSteps() {
        String url = "https://eda.rambler.ru/recepty/vypechka-deserty/yablochnyy-pirog-s-vanilnym-kremom-188643";
        String original = "Молоко, 350 л";
        var line = new IngredientLineParser().parse(original, AppLocale.RU);
        assertThat(ReviewedRecipeIngredients.resolve(url, line, List.of("Влить 250 мл молока."))).isSameAs(line);
        var parsed = new ParsedRecipe("Пирог", null, null, 10, 30, List.of("Выпечка и десерты"),
                List.of(), null, null, List.of(original), List.of(new ParsedRecipe.Step("Влить 250 мл молока.", null),
                new ParsedRecipe.Step("Влить 100 мл молока.", null)));
        var content = new RecipeContentFactory(new IngredientLineParser())
                .create(parsed, AppLocale.RU, matcher, new MatchingStats(), url);
        var milk = content.ingredients().getFirst();
        assertThat(milk.getOriginalText()).isEqualTo(original);
        assertThat(milk.getUnit()).isEqualTo(MeasureUnit.L);
        assertThat(milk.getQuantity()).isEqualByComparingTo("350");
        assertThat(milk.getGramsPerPortion()).isEqualByComparingTo("36.05");
    }

    @Test
    void reviewedLineRequiresSameSourceAmountAndInstruction() {
        String url = "https://eda.rambler.ru/recepty/osnovnye-blyuda/bistro-obzharennij-tunec-15637";
        var line = new IngredientLineParser().parse("Тунец, 400 г", AppLocale.RU);
        var steps = List.of("Перевернуть рыбу плоской лопаточкой.");
        assertThat(code(ReviewedRecipeIngredients.resolve(url, line, steps).name())).isEqualTo("tuna");
        assertThat(code(ReviewedRecipeIngredients.resolve("other", line, steps).name())).isEqualTo("tuna_canned");
        assertThat(code(ReviewedRecipeIngredients.resolve(url, line, List.of("Слить жидкость.")).name()))
                .isEqualTo("tuna_canned");
        var can = new IngredientLineParser().parse("Тунец, 1 банка", AppLocale.RU);
        assertThat(code(ReviewedRecipeIngredients.resolve(url, can, steps).name())).isEqualTo("tuna_canned");
        assertThat(code("Постное масло")).isNull();
    }

    @Test
    void vealTenderloinHasItsOwnRawProfileAndKeepsTheMeatRestrictions() {
        var cut = byCode("veal_tenderloin");
        assertThat(matcher.match("Veal fillet", AppLocale.EN)).contains(cut);
        assertThat(cut.getDiet()).isEqualTo(Diet.NON_VEGETARIAN);
        assertThat(cut.getAllergens()).isEqualTo(byCode("beef").getAllergens());
        assertThat(cut.gramsPerUnit(MeasureUnit.SLICE)).isEqualByComparingTo("100");
        assertThat(cut.gramsPerUnit(MeasureUnit.PIECE)).isEqualByComparingTo("250");
        assertThat(cut.nutrientsEditableByImport()).isFalse();
        var per100 = cut.nutritionPer100g().orElseThrow();
        assertThat(per100.kcal()).isEqualByComparingTo("97");
        assertThat(per100.protein()).isEqualByComparingTo("19");
        assertThat(per100.fat()).isEqualByComparingTo("2.3");
        assertThat(per100.carbs()).isZero();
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
            cream_22,           , 222
            cream_23,           , 232
            ghee,         173412, 876
            hot_smoked_pink_salmon, , 164.6
            halloumi,           , 325
            """)
    void correctedProfilesAreAvailableWithoutCallingFdc(String code, String fdcId, String kcal) {
        Ingredient ingredient = byCode(code);
        assertThat(ingredient.getFdcId()).isEqualTo(fdcId);
        assertThat(ingredient.nutrientsEditableByImport()).isEqualTo(fdcId != null);
        assertThat(ingredient.nutritionPer100g()).hasValueSatisfying(
                facts -> assertThat(facts.kcal()).isEqualByComparingTo(kcal));
    }

    @Test
    void specificFoodsKeepParentDietAndAllergens() {
        for (String code : List.of("cream_22", "cream_23", "ghee")) {
            assertThat(byCode(code).getDiet()).isEqualTo(Diet.VEGETARIAN);
            assertThat(byCode(code).getAllergens()).containsExactly(Allergen.LACTOSE);
        }
        Ingredient fish = byCode("hot_smoked_pink_salmon");
        assertThat(fish.getDiet()).isEqualTo(Diet.NON_VEGETARIAN);
        assertThat(fish.getAllergens()).containsExactly(Allergen.FISH);
    }

    @Test
    void reviewedRootHasSeparatePurchaseAndEdibleWeightsAndKeepsTheSource() {
        String url = "https://eda.rambler.ru/recepty/osnovnye-blyuda/pyure-iz-kornya-seldereya-153106";
        String original = "Корень сельдерея, 1 штука";
        var parsed = new ParsedRecipe("Пюре", null, null, 5, 30, List.of("Основные блюда"), List.of(),
                null, null, List.of(original), List.of(new ParsedRecipe.Step("Корень сельдерея очистить.", null),
                new ParsedRecipe.Step("Пюрировать погружным блендером.", null)));
        var factory = new RecipeContentFactory(new IngredientLineParser());
        var root = factory.create(parsed, AppLocale.RU, matcher, new MatchingStats(), url).ingredients().getFirst();
        assertThat(root.getOriginalText()).isEqualTo(original);
        assertThat(root.getQuantity()).isEqualByComparingTo("1");
        assertThat(root.getUnit()).isEqualTo(MeasureUnit.PIECE);
        assertThat(root.getGramsPerPortion()).isEqualByComparingTo("100");
        assertThat(root.nutritionGrams()).isEqualByComparingTo("80");
        var facts = RecipeNutritionCalculator.perPortion(List.of(root), Map.of(root.getIngredientId(), byCode("celery")));
        assertThat(facts.orElseThrow().kcal()).isEqualByComparingTo("33.6");

        var other = factory.create(parsed, AppLocale.RU, matcher, new MatchingStats(), "other").ingredients().getFirst();
        assertThat(other.hasReviewedYield()).isFalse();
        assertThat(other.nutritionGrams()).isEqualByComparingTo("8");
    }

    @Test
    void restoreFillingOnlyForUnchangedCakeAndConfirmedQuantities() {
        String url = "https://eda.rambler.ru/recepty/vypechka-deserty/nezhnij-zavarnoj-tort-so-smetannim-kremom-37694";
        var lines = List.of("Куриное яйцо, 4 штуки", "Вода, 125 мл", "Пшеничная мука, 150 г",
                "Сливочное масло, 90 г", "Молоко, 125 мл", "Соль,  щепотка");
        var steps = List.of("Для крема взбиваем сметану (700 грамм, жирность выше 20%) со стаканом сахара (150 грамм).");
        var completed = ReviewedRecipeIngredients.complete(url, lines, steps);
        assertThat(completed).startsWith(lines.toArray(String[]::new))
                .endsWith("Сметана жирностью выше 20%, 700 г", "Сахар, 150 г").hasSize(8);
        assertThat(ReviewedRecipeIngredients.complete(url, completed, steps)).isSameAs(completed);
        assertThat(ReviewedRecipeIngredients.complete(url, completed.subList(0, 7), steps)).hasSize(7);
        assertThat(ReviewedRecipeIngredients.complete("other", lines, steps)).isSameAs(lines);
        assertThat(ReviewedRecipeIngredients.complete(url, lines, List.of("Взбить крем."))).isSameAs(lines);
        assertThat(code("Сметана жирностью выше 20%")).isEqualTo("sour_cream");
        assertThat(allergens("Сметана жирностью выше 20%")).contains(Allergen.LACTOSE);
    }

    @Test
    void gingerAleDoesNotBypassOtherAlcoholOrBecomeAMeal() {
        assertThat(RecipeClassifier.mealCategory(List.of("Напитки"), "Пунш",
                List.of("Имбирный эль"), List.of("Охладить."))).isEqualTo(MealCategory.DRINK);
        assertThat(MealCategory.STANDALONE).doesNotContain(MealCategory.DRINK);
        assertThat(DrinkClassifier.excluded("пунш", List.of("Имбирный эль", "Ром"), List.of())).isTrue();
        assertThat(DrinkClassifier.excluded("пунш", List.of("Имбирный эль"), List.of("Добавить водку"))).isTrue();
        assertThat(DrinkClassifier.excluded("пунш", List.of("Светлый эль"), List.of())).isTrue();
        assertThat(DrinkClassifier.excluded("пунш", List.of("Имбирный эль алкогольный"), List.of())).isTrue();
    }

    @Test
    void hamachiIsFishAndNotTuna() {
        assertThat(code("Хамачи")).isEqualTo("hamachi");
        assertThat(allergens("Хамачи")).containsExactly(Allergen.FISH);
        assertThat(byCode("hamachi").getDiet()).isEqualTo(Diet.NON_VEGETARIAN);
        assertThat(byCode("hamachi").nutritionPer100g().orElseThrow().kcal()).isEqualByComparingTo("146");
    }

    @Test
    void reviewedGrenadierIsFishEvenBeforeEdibleYieldIsKnown() {
        var line = new IngredientLineParser().parse("Черный гренадер, 1 штука", AppLocale.RU);
        var fish = ReviewedRecipeIngredients.resolve(
                "https://eda.rambler.ru/recepty/osnovnye-blyuda/zapechennaya-tushka-chernogo-grenadera-s-ovoschami-139359",
                line, List.of("Потрошеную тушку черного гренадера весом примерно 600 грамм сначала промыть."));
        assertThat(code(fish.name())).isEqualTo("white_fish");
        assertThat(allergens(fish.name())).contains(Allergen.FISH);
        assertThat(fish.quantity()).isEqualByComparingTo("600");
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
