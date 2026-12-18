package org.smart.meal.catalog.importer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.smart.meal.catalog.Cuisine;
import org.smart.meal.catalog.Difficulty;
import org.smart.meal.catalog.Equipment;
import org.smart.meal.catalog.MealCategory;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SourceAdaptersAndClassifierTest {

    @Test
    void edaRuAdapterRecognisesRecipeUrlsAndDerivesCode() {
        EdaRuParser adapter = new EdaRuParser();

        assertThat(adapter.isRecipeUrl("https://eda.rambler.ru/recepty/sendvichi/kruassan-s-tuncom-i-ogurcom-191524")).isTrue();
        assertThat(adapter.isRecipeUrl("https://eda.ru/recepty/supy/borsch-12345")).isTrue();
        assertThat(adapter.isRecipeUrl("https://eda.rambler.ru/recepty/sendvichi")).isFalse();
        assertThat(adapter.isRecipeUrl("https://eda.rambler.ru/journal/kak-varit-ris-123")).isFalse();
        assertThat(adapter.recipeCode("https://eda.rambler.ru/recepty/sendvichi/kruassan-s-tuncom-i-ogurcom-191524"))
                .isEqualTo("kruassan_s_tuncom_i_ogurcom_191524");
        assertThat(adapter.isRecipeSitemap("https://eda.rambler.ru/sitemap/map_RecipePagesGroup_https_0.xml.gz")).isTrue();
        assertThat(adapter.isRecipeSitemap("https://eda.rambler.ru/sitemap/map_ArticlePagesGroup_https_0.xml.gz")).isFalse();
    }

    @Test
    void mapsSourceCuisinesAndCategories() {
        assertThat(RecipeClassifier.cuisine(List.of("Французская кухня"))).isEqualTo(Cuisine.FRENCH);
        assertThat(RecipeClassifier.cuisine(List.of("Кипрская кухня"))).isEqualTo(Cuisine.GREEK);
        assertThat(RecipeClassifier.cuisine(List.of("Thai"))).isEqualTo(Cuisine.ASIAN);
        assertThat(RecipeClassifier.cuisine(List.of("Эфиопская кухня"))).isEqualTo(Cuisine.OTHER);
        assertThat(RecipeClassifier.cuisine(List.of())).isEqualTo(Cuisine.OTHER);

        assertThat(RecipeClassifier.mealCategory(List.of("Завтраки"), "")).isEqualTo(MealCategory.BREAKFAST);
        assertThat(RecipeClassifier.mealCategory(List.of("Супы"), "")).isEqualTo(MealCategory.SOUP);
        assertThat(RecipeClassifier.mealCategory(List.of("Выпечка и десерты"), "")).isEqualTo(MealCategory.DESSERT);
        assertThat(RecipeClassifier.mealCategory(List.of("Сэндвичи"), "")).isEqualTo(MealCategory.SNACK);
        assertThat(RecipeClassifier.mealCategory(List.of("Паста и пицца"), "")).isEqualTo(MealCategory.MAIN);
        assertThat(RecipeClassifier.mealCategory(List.of("Dinner"), "")).isEqualTo(MealCategory.MAIN);
        assertThat(RecipeClassifier.mealCategory(List.of("Напитки"), "")).as("not a meal").isNull();
        assertThat(RecipeClassifier.mealCategory(List.of(), "")).isNull();
    }

    @ParameterizedTest(name = "{0}: {1} -> {2}")
    @CsvSource(delimiter = '|', nullValues = "NULL", textBlock = """
            Заготовки        | Томатная икра                          | SNACK
            Заготовки        | Соленые огурцы в банке по-простому     | SNACK
            Заготовки        | Соленые грузди (холодный способ)       | SNACK
            Заготовки        | Яблоки на зиму маринованные            | SNACK
            Заготовки        | Сладкий перец на зиму в маринаде       | SNACK
            Заготовки        | Салат из баклажанов на зиму            | SALAD
            Заготовки        | Варенье из сливы с миндалем            | NULL
            Заготовки        | Компот из желтой сливы и яблок на зиму | NULL
            Заготовки        | Ткемали из желтой сливы                | NULL
            Заготовки        | Персики в сиропе                       | NULL
            Заготовки        | Вяленая слива на зиму                  | NULL
            Соусы и маринады | Домашний сыр из кефира                 | SNACK
            Соусы и маринады | Соус из греческого йогурта с огурцом   | NULL
            Соусы и маринады | Томатный соус к мясу                   | NULL
            Соусы и маринады | Маринад для селедки                    | NULL
            Соусы и маринады | Заправка с орехами для салата «Цезарь» | NULL
            Напитки          | Освежающий напиток с огурцом и мятой   | NULL
            """)
    void preservesAndSaucesAreDishesOnlyByTitle(String category, String title, MealCategory expected) {
        assertThat(RecipeClassifier.mealCategory(List.of(category), title)).isEqualTo(expected);
    }

    @Test
    void sourceMealCategoryWinsOverTitle() {
        assertThat(RecipeClassifier.mealCategory(List.of("Закуски"), "Соус к мясу")).isEqualTo(MealCategory.SNACK);
    }

    @Test
    void extractsEquipmentFromSteps() {
        assertThat(RecipeClassifier.equipment(List.of("Нарезать лук ножом.", "Обжарить на сковороде.", "Запекать в духовке 20 минут.")))
                .containsExactlyInAnyOrder(Equipment.KNIFE, Equipment.PAN, Equipment.OVEN);
        assertThat(RecipeClassifier.equipment(List.of("Cook in a slow cooker on low for 8 hours.")))
                .containsExactly(Equipment.MULTICOOKER);
        assertThat(RecipeClassifier.equipment(List.of("Mix everything."))).isEmpty();
    }

    @Test
    void estimatesDifficulty() {
        assertThat(RecipeClassifier.difficulty(15, 3, 6)).isEqualTo(Difficulty.EASY);
        assertThat(RecipeClassifier.difficulty(60, 8, 10)).isEqualTo(Difficulty.MEDIUM);
        assertThat(RecipeClassifier.difficulty(180, 5, 5)).isEqualTo(Difficulty.HARD);
        assertThat(RecipeClassifier.difficulty(null, 3, 3)).as("unknown time is not easy").isEqualTo(Difficulty.MEDIUM);
    }
}
