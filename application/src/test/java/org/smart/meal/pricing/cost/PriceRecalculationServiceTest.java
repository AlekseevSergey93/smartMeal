package org.smart.meal.pricing.cost;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.smart.meal.TestRecipes;
import org.smart.meal.TestcontainersConfiguration;
import org.smart.meal.pricing.RecipeCostQuery;
import org.smart.meal.pricing.TestStores;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Availability score of recipes (catalog) and portion costs (Redis) from matched products of enabled stores.
 * Every recipe ingredient line of {@link TestRecipes} weighs 100 g per portion.
 * <p>
 * The recalculation updates all recipes of the shared database: scores of recipes of other tests are
 * restored after each test.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class PriceRecalculationServiceTest {

    @Autowired
    private PriceRecalculationService recalculation;

    @Autowired
    private RecipeCostQuery costs;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private StringRedisTemplate redis;

    @Autowired
    private RecipeCostCache cache;

    @Autowired
    private PortionCostComputation computation;

    private TestStores stores;
    private TestRecipes recipes;
    private final Map<UUID, BigDecimal> savedScores = new HashMap<>();

    @BeforeEach
    void setUp() {
        jdbc.query("SELECT id, availability_score FROM recipe",
                rs -> {
                    savedScores.put(rs.getObject(1, UUID.class), rs.getBigDecimal(2));
                });
        stores = new TestStores(jdbc);
        recipes = new TestRecipes(jdbc);
    }

    @AfterEach
    void tearDown() {
        stores.deleteTestStores();
        jdbc.batchUpdate("UPDATE recipe SET availability_score = ? WHERE id = ?",
                savedScores.entrySet().stream().map(e -> new Object[]{e.getValue(), e.getKey()}).toList());
        redis.delete(RecipeCostCache.KEY);
    }

    @Test
    void scoresAvailabilityAndCostsPlannableRecipes() {
        TestStores.Store store = stores.store();
        // feta: 400 g for 4.00 → 0.01 €/g; tomato: 1 kg for 3.00, on promotion 2.00 → 0.002 €/g
        stores.product(store, "Feta 400g").pack("400", "G").price("4.00").match("feta", "AUTO", "1").insert();
        stores.product(store, "Tomatoes 1kg").pack("1000", "G").price("3.00").promo("2.00")
                .match("tomato", "CONFIRMED", "1").insert();
        // not usable: uncertain match, rejected, deleted product, disabled store
        stores.product(store, "Eggs X6").pack("6", "PCS").match("egg", "PENDING", "0.5").insert();
        stores.product(store, "Rice?").pack("1000", "G").match("rice", "REJECTED", null).insert();
        stores.product(store, "Pasta 500g").pack("500", "G").match("pasta", "AUTO", "1").deleted().insert();
        TestStores.Store disabled = stores.store("en", "OFFLINE", false);
        stores.product(disabled, "Chicken breast 1kg").pack("1000", "G").match("chicken_breast", "AUTO", "1").insert();

        UUID salad = recipes.recipe("SALAD", 300).ingredients("feta", "tomato").insert();
        UUID omelet = recipes.recipe("BREAKFAST", 400).ingredients("feta", "egg").insert();
        UUID withSalt = recipes.recipe("SALAD", 200).ingredients("tomato", "salt").insert();
        UUID chicken = recipes.recipe("MAIN", 500).ingredients("chicken_breast", "rice", "pasta").insert();
        UUID draft = recipes.recipe("SALAD", 300).status("IMPORTED").ingredients("feta").insert();

        PriceRecalculationService.Result result = recalculation.recalculate();

        assertThat(score(salad)).isEqualByComparingTo("1");
        assertThat(score(omelet)).isEqualByComparingTo("0.5");
        assertThat(score(withSalt)).as("staples are at home").isEqualByComparingTo("1");
        assertThat(score(chicken)).isEqualByComparingTo("0");
        assertThat(score(draft)).isEqualByComparingTo("1");

        Map<UUID, BigDecimal> known = costs.portionCosts(List.of(salad, omelet, withSalt, chicken, draft));
        assertThat(known).containsOnlyKeys(salad, withSalt);
        assertThat(known.get(salad)).isEqualByComparingTo("1.20");     // 100 g × 0.01 + 100 g × 0.002
        assertThat(known.get(withSalt)).isEqualByComparingTo("0.20");  // salt is a staple
        assertThat(result.pricedIngredients()).isGreaterThanOrEqualTo(2);
        assertThat(result.recipesCosted()).isGreaterThanOrEqualTo(2);
    }

    @Test
    void scoresWhatGoesIntoTheCartAndRequiresAConvertiblePackOnlyForPositiveWeights() {
        TestStores.Store store = stores.store();
        stores.product(store, "Feta").match("feta", "CONFIRMED", "1").insert();
        stores.product(store, "Tomatoes").pack("500", "G").match("tomato", "AUTO", "1").insert();
        UUID missingMain = recipes.recipe("MAIN", 500)
                .ingredients("chicken_breast", "salt", "olive_oil", "sugar", "black_pepper").insert();
        UUID weighed = recipes.recipe("SALAD", 300).ingredients("feta", "tomato", "tomato", "salt").insert();
        UUID toTaste = recipes.recipe("MAIN", 300).ingredients("feta").insert();
        UUID missingToTaste = recipes.recipe("MAIN", 300).ingredients("rice").insert();
        UUID mixed = recipes.recipe("MAIN", 300).ingredients("feta", "feta").insert();
        UUID unmatched = recipes.recipe("MAIN", 300).ingredients("no_such_code").insert();
        jdbc.update("""
                UPDATE recipe_ingredient SET grams_per_portion = 0, to_taste = true
                WHERE recipe_id IN (?, ?, ?) AND position = 0
                """, toTaste, missingToTaste, mixed);
        recalculation.recalculate();

        assertThat(score(missingMain)).isEqualByComparingTo("0");
        assertThat(score(weighed)).isEqualByComparingTo("0.5");
        assertThat(score(toTaste)).isEqualByComparingTo("1");
        assertThat(score(missingToTaste)).isEqualByComparingTo("0");
        assertThat(score(mixed)).isEqualByComparingTo("0");
        assertThat(score(unmatched)).isEqualByComparingTo("0");
    }

    @Test
    void costsOfAPreviousCalculationAreReplaced() {
        TestStores.Store store = stores.store();
        stores.product(store, "Feta 400g").pack("400", "G").price("4.00").match("feta", "AUTO", "1").insert();
        UUID salad = recipes.recipe("SALAD", 300).ingredients("feta").insert();
        recalculation.recalculate();
        assertThat(costs.portionCosts(List.of(salad))).containsKey(salad);

        stores.deleteTestStores();
        recalculation.recalculate();

        assertThat(costs.portionCosts(List.of(salad))).isEmpty();
        assertThat(cache.find(List.of(salad))).as("an empty result is still a filled cache").contains(Map.of());
        assertThat(score(salad)).isEqualByComparingTo("0");
    }

    @Test
    void costsAreCalculatedFromTheDatabaseWhenTheCacheIsLost() {
        TestStores.Store store = stores.store();
        stores.product(store, "Feta 400g").pack("400", "G").price("4.00").match("feta", "AUTO", "1").insert();
        UUID salad = recipes.recipe("SALAD", 300).ingredients("feta").insert();
        recalculation.recalculate();

        redis.delete(RecipeCostCache.KEY); // e.g. Redis restarted without persistence

        assertThat(cache.find(List.of(salad))).isEmpty();
        assertThat(costs.portionCosts(List.of(salad))).containsEntry(salad, new BigDecimal("1.00"));
    }

    @Test
    void costsAreCalculatedFromTheDatabaseWhenRedisIsDown() {
        TestStores.Store store = stores.store();
        stores.product(store, "Feta 400g").pack("400", "G").price("4.00").match("feta", "AUTO", "1").insert();
        UUID salad = recipes.recipe("SALAD", 300).ingredients("feta").insert();
        UUID unknown = recipes.recipe("SALAD", 300).ingredients("feta", "egg").insert();

        LettuceConnectionFactory deadRedis = new LettuceConnectionFactory(new RedisStandaloneConfiguration("localhost", 1),
                LettuceClientConfiguration.builder().commandTimeout(Duration.ofMillis(300)).build());
        deadRedis.afterPropertiesSet();
        try {
            RecipeCostQuery withoutRedis = new RecipeCostQuery(new RecipeCostCache(new StringRedisTemplate(deadRedis)),
                    computation);

            Map<UUID, BigDecimal> known = withoutRedis.portionCosts(List.of(salad, unknown));

            assertThat(known).containsOnlyKeys(salad);
            assertThat(known.get(salad)).isEqualByComparingTo("1.00");
        } finally {
            deadRedis.destroy();
        }
    }

    @Test
    void unknownRecipesHaveNoCost() {
        assertThat(costs.portionCosts(List.of(UUID.randomUUID()))).isEmpty();
        assertThat(costs.portionCosts(List.of())).isEmpty();
    }

    private BigDecimal score(UUID recipeId) {
        return jdbc.queryForObject("SELECT availability_score FROM recipe WHERE id = ?", BigDecimal.class, recipeId);
    }
}
