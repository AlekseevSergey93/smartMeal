package org.smart.meal.catalog.dedup;

import org.junit.jupiter.api.Test;
import org.smart.meal.TestRecipes;
import org.smart.meal.TestcontainersConfiguration;
import org.smart.meal.catalog.domain.RecipeDuplicateCandidateRepository;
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
    void chocolateChangesMuffinsButSaltAloneDoesNot(
            @Autowired JdbcTemplate jdbc, @Autowired RecipeDeduplicator deduplicator,
            @Autowired RecipeDuplicateCandidateRepository candidates) {
        TestRecipes recipes = new TestRecipes(jdbc);
        var base = recipes.recipe("DESSERT", 350)
                .ingredients("flour", "milk", "egg", "butter", "sugar", "cinnamon").insert();
        var chocolate = recipes.recipe("DESSERT", 350)
                .ingredients("flour", "milk", "egg", "butter", "sugar", "cinnamon", "chocolate").insert();
        var salted = recipes.recipe("DESSERT", 350)
                .ingredients("flour", "milk", "egg", "butter", "sugar", "cinnamon", "salt").insert();

        deduplicator.deduplicate();
        candidates.flush(); // The test transaction is still open when JDBC checks the JPA writes.

        assertThat(jdbc.queryForObject("SELECT duplicate_of IS NULL FROM recipe WHERE id = ?", Boolean.class, chocolate))
                .isTrue();
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM recipe_duplicate_candidate
                WHERE (recipe_id = ? AND candidate_id = ?) OR (recipe_id = ? AND candidate_id = ?)
                """, Integer.class, base, chocolate, chocolate, base)).isOne();
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM recipe
                WHERE (id = ? AND duplicate_of = ?) OR (id = ? AND duplicate_of = ?)
                """, Integer.class, base, salted, salted, base)).isOne();
    }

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
