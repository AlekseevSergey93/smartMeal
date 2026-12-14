package org.smart.meal.nutrition.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.smart.meal.nutrition.FoodNutrients;

import java.io.IOException;
import java.io.InputStream;

import static org.assertj.core.api.Assertions.assertThat;

class FdcNutrientMapperTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void mapsSearchResultUsingAtwaterEnergyWhenEnergyIsMissing() throws IOException {
        JsonNode foods = read("search-chicken-breast.json").get("foods");

        assertThat(FdcNutrientMapper.map(foods.get(0))).as("food without energy is unusable").isEmpty();

        FoodNutrients chicken = FdcNutrientMapper.map(foods.get(1)).orElseThrow();
        assertThat(chicken.sourceId()).isEqualTo("2646170");
        assertThat(chicken.per100g().kcal()).isEqualByComparingTo("106");
        assertThat(chicken.per100g().protein()).isEqualByComparingTo("22.5");
        assertThat(chicken.per100g().fat()).isEqualByComparingTo("1.93");
        assertThat(chicken.per100g().carbs()).isEqualByComparingTo("0");
        assertThat(chicken.per100g().fiber()).as("missing nutrient is 0").isEqualByComparingTo("0");
        // salt = 65.8 mg sodium × 2.5 / 1000
        assertThat(chicken.per100g().salt()).isEqualByComparingTo("0.165");
    }

    @Test
    void mapsFoodDetailsShape() throws IOException {
        FoodNutrients tomato = FdcNutrientMapper.map(read("food-tomato.json")).orElseThrow();

        assertThat(tomato.sourceId()).isEqualTo("171705");
        assertThat(tomato.description()).isEqualTo("Tomatoes, red, ripe, raw");
        assertThat(tomato.per100g().kcal()).isEqualByComparingTo("18");
        assertThat(tomato.per100g().carbs()).isEqualByComparingTo("3.89");
        assertThat(tomato.per100g().fiber()).isEqualByComparingTo("1.2");
        assertThat(tomato.per100g().sugar()).isEqualByComparingTo("2.63");
    }

    private JsonNode read(String name) throws IOException {
        try (InputStream in = getClass().getResourceAsStream("/fixtures/fdc/" + name)) {
            return mapper.readTree(in);
        }
    }
}
