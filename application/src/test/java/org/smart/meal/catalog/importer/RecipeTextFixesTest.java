package org.smart.meal.catalog.importer;

import org.junit.jupiter.api.Test;
import org.smart.meal.catalog.domain.RecipeContent;

import java.io.StringReader;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RecipeTextFixesTest {

    private static final String URL = "https://eda.ru/recepty/1";

    @Test
    void fixesTitleDescriptionAndStepsInFileOrder() {
        RecipeTextFixes fixes = RecipeTextFixes.parse(new StringReader("""
                # comment
                %1$s\ttitle\tшампьноны\tшампиньоны
                %1$s\tdescription\t180&#176;C\t180°C
                %1$s\tstep:2\tна на части\tна части
                %1$s\tstep:2\tмайонежом\tмайонезом
                %1$s\tstep:1\tстрока\\nвторая\tстрока\\n\\\\вторая

                https://eda.ru/recepty/2\ttitle\tОдин\tДва
                """.formatted(URL)));

        RecipeContent fixed = fixes.fix(URL, content("Жареные шампьноны", "Запекать при 180&#176;C",
                "Первая строка\nвторая", "Разрезать на на части, смазать майонежом"));

        assertThat(fixed.title()).isEqualTo("Жареные шампиньоны");
        assertThat(fixed.description()).isEqualTo("Запекать при 180°C");
        assertThat(fixed.steps()).extracting(RecipeContent.StepContent::text)
                .containsExactly("Первая строка\n\\вторая", "Разрезать на части, смазать майонезом");
        assertThat(fixed.steps().get(1).imageUrl()).isEqualTo("https://img/2");
        assertThat(fixed.servings()).isEqualTo(2);
    }

    @Test
    void skipsFragmentsThatAreMissingOrAmbiguousAndOtherRecipes() {
        RecipeTextFixes fixes = RecipeTextFixes.parse(new StringReader("""
                %1$s\ttitle\tсоль\tсоли
                %1$s\tdescription\tнет такого\tесть
                %1$s\tstep:5\tшаг\tэтап
                """.formatted(URL)));
        RecipeContent content = content("соль и соль", null, "шаг");

        assertThat(fixes.fix(URL, content)).isEqualTo(content);
        assertThat(fixes.fix("https://eda.ru/recepty/other", content)).isSameAs(content);
    }

    @Test
    void reapplyingToFixedTextChangesNothing() {
        RecipeTextFixes fixes = RecipeTextFixes.parse(new StringReader(URL + "\ttitle\tна на\tна\n"));
        RecipeContent once = fixes.fix(URL, content("на на тарелку", null));

        assertThat(fixes.fix(URL, once)).isEqualTo(once);
    }

    @Test
    void rejectsInvalidRows() {
        for (String row : List.of(URL + "\ttitle\tодин", URL + "\tsteps:1\tа\tб", URL + "\tstep:0\tа\tб",
                URL + "\ttitle\t\tб", URL + "\ttitle\tна\tна на", URL + "\ttitle\tа\\x\tб")) {
            assertThatThrownBy(() -> RecipeTextFixes.parse(new StringReader(row)))
                    .isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    void bundledFileIsValid() {
        assertThat(RecipeTextFixes.load(RecipeTextFixes.class.getResourceAsStream("/recipe-text-fixes.tsv")))
                .isNotNull();
    }

    private static RecipeContent content(String title, String description, String... steps) {
        List<RecipeContent.StepContent> stepContents = new java.util.ArrayList<>();
        for (int i = 0; i < steps.length; i++) {
            stepContents.add(new RecipeContent.StepContent(steps[i], null, "https://img/" + (i + 1)));
        }
        return new RecipeContent(title, description, 2, 30, null, null, null, null, null, null,
                List.of(), List.copyOf(stepContents), Set.of());
    }
}
