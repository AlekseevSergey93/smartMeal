package org.smart.meal.catalog.importer;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JsonLdRecipeParsingTest {

    private final JsonLdRecipeExtractor extractor = new JsonLdRecipeExtractor();
    private final JsonLdRecipeParser parser = new JsonLdRecipeParser();

    @Test
    void parsesEdaRuRecipeFromGraph() throws IOException {
        JsonNode node = extractor.extract(fixture("eda/omelet.html")).orElseThrow();
        ParsedRecipe recipe = parser.parse(node);

        assertThat(recipe.name()).isEqualTo("Омлет с помидорами и сыром");
        assertThat(recipe.servings()).isEqualTo(2);
        assertThat(recipe.totalTimeMin()).isEqualTo(15);
        assertThat(recipe.categories()).containsExactly("Завтраки");
        assertThat(recipe.cuisines()).containsExactly("Французская кухня");
        assertThat(recipe.kcal()).isEqualByComparingTo("300");
        assertThat(recipe.imageUrl()).isEqualTo("https://img.example/eda/omelet.jpg");
        assertThat(recipe.ingredientLines()).hasSize(6).first().isEqualTo("Яйца, 4 штуки");
        assertThat(recipe.steps()).hasSize(3);
        assertThat(recipe.steps().get(0).text()).isEqualTo("Взбить яйца с солью и перцем.");
        assertThat(recipe.steps().get(0).imageUrl()).isEqualTo("https://img.example/eda/step1.jpg");
    }

    @Test
    void parsesRecipeFromTopLevelArrayWithSections() throws IOException {
        JsonNode node = extractor.extract(fixture("generic/top-level-array.html")).orElseThrow();
        ParsedRecipe recipe = parser.parse(node);

        assertThat(recipe.name()).isEqualTo("Quick Beef Stir-Fry");
        assertThat(recipe.description()).isEqualTo("A quick & easy stir-fry with beef and vegetables.");
        assertThat(recipe.servings()).isEqualTo(4);
        assertThat(recipe.totalTimeMin()).isEqualTo(20);
        assertThat(recipe.categories()).containsExactly("Dinner");
        assertThat(recipe.cuisines()).containsExactly("Asian");
        assertThat(recipe.kcal()).isEqualByComparingTo("297");
        assertThat(recipe.imageUrl()).isEqualTo("https://img.example/generic/stir-fry.jpg");
        assertThat(recipe.keywords()).isNull();
        // HowToSection is flattened
        assertThat(recipe.steps()).extracting(ParsedRecipe.Step::text).containsExactly(
                "Heat vegetable oil in a large wok or skillet over medium-high heat.",
                "Cook and stir beef until browned, 3 to 4 minutes.",
                "Add broccoli, bell pepper and carrots; stir in soy sauce & season.");
        assertThat(recipe.steps().get(1).imageUrl()).isEqualTo("https://img.example/generic/step2.jpg");
    }

    @Test
    void pageWithoutRecipeJsonLdHasNoRecipe() throws IOException {
        assertThat(extractor.extract(fixture("eda/no-recipe.html"))).isEmpty();
        assertThat(extractor.extract("<html><script type=\"application/ld+json\">{broken</script></html>")).isEmpty();
    }

    @Test
    void recipeWithoutIngredientsIsRejected() throws IOException {
        JsonNode node = extractor.extract("""
                <script type="application/ld+json">{"@type":"Recipe","name":"Empty"}</script>
                """).orElseThrow();

        assertThatThrownBy(() -> parser.parse(node)).isInstanceOf(RecipeParseException.class);
    }

    @Test
    void plainTextInstructionsAreSplitIntoSteps() throws IOException {
        JsonNode node = extractor.extract("""
                <script type="application/ld+json">
                {"@type":"Recipe","name":"T","recipeIngredient":["1 egg"],"recipeYield":3,
                 "recipeInstructions":"Boil water.\\nAdd the egg."}
                </script>
                """).orElseThrow();
        ParsedRecipe recipe = parser.parse(node);

        assertThat(recipe.servings()).isEqualTo(3);
        assertThat(recipe.steps()).extracting(ParsedRecipe.Step::text).containsExactly("Boil water.", "Add the egg.");
    }

    static String fixture(String path) throws IOException {
        try (InputStream in = JsonLdRecipeParsingTest.class.getResourceAsStream("/fixtures/" + path)) {
            if (in == null) {
                throw new IOException("Fixture not found: " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
