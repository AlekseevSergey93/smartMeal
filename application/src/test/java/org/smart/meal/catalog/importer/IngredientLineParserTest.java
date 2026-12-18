package org.smart.meal.catalog.importer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.smart.meal.catalog.domain.MeasureUnit;
import org.smart.meal.i18n.AppLocale;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class IngredientLineParserTest {

    private final IngredientLineParser parser = new IngredientLineParser();

    @ParameterizedTest(name = "RU: {0}")
    @CsvSource(delimiter = '|', textBlock = """
            Сербская брынза, 40 г                   | Сербская брынза                   | 40   | G
            Круассан, 1 штука                       | Круассан                          | 1    | PIECE
            Консервированный тунец в собственном соку, 1 банка | Консервированный тунец в собственном соку | 1 | CAN
            Мука пшеничная, 1,5 стакана             | Мука пшеничная                    | 1.5  | GLASS
            Сахар, 2 столовые ложки                 | Сахар                             | 2    | TBSP
            Соль, 1/2 чайной ложки                  | Соль                              | 0.5  | TSP
            Ванилин, 1 ч. л.                        | Ванилин                           | 1    | TSP
            Масло растительное, 2 ст. л.            | Масло растительное                | 2    | TBSP
            Молоко, 0,5 л                           | Молоко                            | 0.5  | L
            Сливки 20%, 200 мл                      | Сливки 20%                        | 200  | ML
            Говядина, 1 кг                          | Говядина                          | 1    | KG
            Чеснок, 2-3 зубчика                     | Чеснок                            | 2.5  | CLOVE
            Петрушка, 1 пучок                       | Петрушка                          | 1    | BUNCH
            Яйца, 2                                 | Яйца                              | 2    | PIECE
            Мускатный орех, щепотка                 | Мускатный орех                    | 1    | PINCH
            Лук, 1 головка                          | Лук                               | 1    | HEAD
            Репчатый лук, 0.5 головок               | Репчатый лук                      | 0.5  | HEAD
            Капуста, 1 кочан                        | Капуста                           | 1    | HEAD
            Сельдерей, 2 стебля                     | Сельдерей                         | 2    | STALK
            Лемонграсс, 5 стеблей                   | Лемонграсс                        | 5    | STALK
            Французский багет, 6 кусков             | Французский багет                 | 6    | SLICE
            Апельсины, 4 дольки                     | Апельсины                         | 4    | SLICE
            Ангостура, 3 дэша                       | Ангостура                         | 3    | PINCH
            200 г муки                              | муки                              | 200  | G
            """)
    void parsesRussianLines(String line, String name, BigDecimal quantity, MeasureUnit unit) {
        ParsedIngredientLine parsed = parser.parse(line, AppLocale.RU);

        assertThat(parsed.name()).isEqualTo(name);
        assertThat(parsed.quantity()).isEqualByComparingTo(quantity);
        assertThat(parsed.unit()).isEqualTo(unit);
        assertThat(parsed.toTaste()).isFalse();
        assertThat(parsed.originalText()).isEqualTo(line);
    }

    @ParameterizedTest(name = "EN: {0}")
    @CsvSource(delimiter = '|', textBlock = """
            1 cup all-purpose flour                 | all-purpose flour                 | 1      | CUP
            1 1/2 cups milk                         | milk                              | 1.5    | CUP
            ½ teaspoon salt                         | salt                              | 0.5    | TSP
            1½ tablespoons olive oil                | olive oil                         | 1.5    | TBSP
            2 tablespoons butter, melted            | butter, melted                    | 2      | TBSP
            3 large eggs                            | large eggs                        | 3      | PIECE
            1 pound ground beef                     | ground beef                       | 1      | LB
            8 ounces spaghetti                      | spaghetti                         | 8      | OZ
            2 cloves garlic, minced                 | garlic, minced                    | 2      | CLOVE
            1 (14.5 ounce) can diced tomatoes       | diced tomatoes                    | 14.5   | OZ
            2 (8 ounce) packages cream cheese, softened | cream cheese, softened        | 16     | OZ
            1 cup of sugar                          | sugar                             | 1      | CUP
            2 to 3 carrots                          | carrots                           | 2.5    | PIECE
            1 pinch ground nutmeg                   | ground nutmeg                     | 1      | PINCH
            1 skinless chicken breast - cut into cubes | skinless chicken breast        | 1      | PIECE
            """)
    void parsesEnglishLines(String line, String name, BigDecimal quantity, MeasureUnit unit) {
        ParsedIngredientLine parsed = parser.parse(line, AppLocale.EN);

        assertThat(parsed.name()).isEqualTo(name);
        assertThat(parsed.quantity()).isEqualByComparingTo(quantity);
        assertThat(parsed.unit()).isEqualTo(unit);
    }

    @ParameterizedTest(name = "to taste: {0}")
    @CsvSource(delimiter = '|', textBlock = """
            Шпинат,  по вкусу                       | Шпинат                  | RU
            Соль, по вкусу                          | Соль                    | RU
            Зелень, для подачи                      | Зелень                  | RU
            Соль, 1 по вкусу                        | Соль                    | RU
            Сахарная пудра, 1 для украшения         | Сахарная пудра          | RU
            salt and ground black pepper to taste   | salt and ground black pepper | EN
            """)
    void recognisesToTasteWithoutAmount(String line, String name, AppLocale locale) {
        ParsedIngredientLine parsed = parser.parse(line, locale);

        assertThat(parsed.name()).isEqualTo(name);
        assertThat(parsed.toTaste()).isTrue();
        assertThat(parsed.quantity()).isNull();
        assertThat(parsed.unit()).isNull();
    }

    @Test
    void keepsQuantityWhenUnitIsUnknown() {
        ParsedIngredientLine parsed = parser.parse("Чеснок, 1 горсть", AppLocale.RU);

        assertThat(parsed.name()).isEqualTo("Чеснок");
        assertThat(parsed.quantity()).isEqualByComparingTo("1");
        assertThat(parsed.unit()).as("weight of an unknown unit must not be guessed").isNull();
    }

    @Test
    void lineWithoutAmountIsJustAName() {
        ParsedIngredientLine parsed = parser.parse("Зелень петрушки", AppLocale.RU);

        assertThat(parsed.name()).isEqualTo("Зелень петрушки");
        assertThat(parsed.quantity()).isNull();
        assertThat(parsed.unit()).isNull();
        assertThat(parsed.toTaste()).isFalse();
    }

    @Test
    void singleLetterUnitDoesNotSwallowWords() {
        ParsedIngredientLine parsed = parser.parse("2 large onions", AppLocale.EN);

        assertThat(parsed.unit()).isEqualTo(MeasureUnit.PIECE);
        assertThat(parsed.name()).isEqualTo("large onions");
    }
}
