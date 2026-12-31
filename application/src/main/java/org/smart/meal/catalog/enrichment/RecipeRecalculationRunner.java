package org.smart.meal.catalog.enrichment;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.smart.meal.catalog.RecipeStatus;
import org.smart.meal.catalog.domain.RecipeRepository;
import org.smart.meal.catalog.importer.IngredientMatcher;
import org.smart.meal.catalog.importer.RecipeContentFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumMap;
import java.util.UUID;

/** Reuse the import rules for recipes affected by a dictionary migration, before any one-shot commands. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RecipeRecalculationRunner implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(RecipeRecalculationRunner.class);
    private final JdbcTemplate jdbc;
    private final RecipeRecalculator recalculator;
    private final RecipeRepository recipes;

    public RecipeRecalculationRunner(JdbcTemplate jdbc, RecipeRecalculator recalculator, RecipeRepository recipes) {
        this.jdbc = jdbc;
        this.recalculator = recalculator;
        this.recipes = recipes;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (!Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT FROM recipe_recalculation)", Boolean.class))) {
            return;
        }
        // Price refreshes write the same recipes in a different order. Serialize writers before loading
        // any recipe state, but keep reads available and never take this lock on an ordinary startup.
        jdbc.execute("LOCK TABLE recipe IN SHARE ROW EXCLUSIVE MODE");
        // Claim and recalculate in the same transaction. On failure the next start retries the entire batch.
        var ids = jdbc.queryForList("DELETE FROM recipe_recalculation RETURNING recipe_id", UUID.class);
        if (ids.isEmpty()) {
            return;
        }
        var ingredients = recalculator.loadIngredients();
        var matcher = new IngredientMatcher(ingredients.values());
        var statuses = new EnumMap<RecipeStatus, Integer>(RecipeStatus.class);
        for (var recipe : recipes.findAllById(ids)) {
            RecipeContentFactory.refreshSplitIngredients(recipe, ingredients, matcher);
            recalculator.recalculate(recipe, ingredients);
            statuses.merge(recipe.getStatus(), 1, Integer::sum);
        }
        log.info("Recalculated {} recipes after dictionary migration: {}", ids.size(), statuses);
    }
}
