package org.smart.meal.catalog.dedup;

import org.junit.jupiter.api.Test;
import org.smart.meal.TestRecipes;
import org.smart.meal.TestcontainersConfiguration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class RecipeDeduplicatorTest {

    @Test
    void equalWeightsFormOneBlockRegardlessOfIngredientOrder(
            @Autowired JdbcTemplate jdbc, @Autowired RecipeDeduplicator deduplicator) {
        TestRecipes recipes = new TestRecipes(jdbc);
        UUID a = recipes.recipe("DESSERT", 327).ingredients("apple", "sugar", "plum").insert();
        UUID b = recipes.recipe("DESSERT", 327).ingredients("plum", "sugar", "apple").insert();

        deduplicator.deduplicate();

        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM recipe
                WHERE (id = ? AND duplicate_of = ?) OR (id = ? AND duplicate_of = ?)
                """, Integer.class, a, b, b, a)).isOne();
    }
}
