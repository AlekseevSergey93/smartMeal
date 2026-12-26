package org.smart.meal.catalog;

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Ingredient lines of many recipes at once (one SQL query), for consumers that aggregate them,
 * such as the shopping list. Unlike {@link RecipeQueryService#ingredients} it returns no texts for display.
 */
@Service
@Transactional(readOnly = true)
public class RecipeIngredientQuery {

    private static final String SQL = """
            SELECT ri.recipe_id, ri.ingredient_id, ri.name, ri.grams_per_portion, ri.to_taste,
                   COALESCE(i.is_staple, FALSE) AS staple
            FROM recipe_ingredient ri
            LEFT JOIN ingredient i ON i.id = ri.ingredient_id
            WHERE ri.recipe_id IN (:recipeIds)
            ORDER BY ri.recipe_id, ri.position
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public RecipeIngredientQuery(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Ids of recipes that can be planned ({@code ACTIVE}, not a duplicate), in id order. */
    public List<UUID> plannableRecipeIds() {
        return jdbc.getJdbcTemplate().queryForList(
                "SELECT id FROM recipe WHERE status = 'ACTIVE' AND duplicate_of IS NULL ORDER BY id", UUID.class);
    }

    /** Distinct non-duplicate recipes that use each ingredient, including recipes awaiting review. */
    public Map<UUID, Long> recipeCounts() {
        Map<UUID, Long> counts = new HashMap<>();
        jdbc.getJdbcTemplate().query("""
                SELECT ri.ingredient_id, count(DISTINCT ri.recipe_id)
                FROM recipe_ingredient ri JOIN recipe r ON r.id = ri.recipe_id
                WHERE ri.ingredient_id IS NOT NULL AND r.duplicate_of IS NULL AND r.status <> 'HIDDEN'
                GROUP BY ri.ingredient_id
                """, rs -> {
            counts.put(rs.getObject(1, UUID.class), rs.getLong(2));
        });
        return counts;
    }

    /** Lines of the given recipes for one portion, in recipe order; unknown recipe ids are skipped. */
    public List<PortionIngredientLine> portionLines(Collection<UUID> recipeIds) {
        if (recipeIds.isEmpty()) {
            return List.of();
        }
        return jdbc.query(SQL, Map.of("recipeIds", List.copyOf(recipeIds)), (rs, row) -> new PortionIngredientLine(
                rs.getObject("recipe_id", UUID.class),
                rs.getObject("ingredient_id", UUID.class),
                rs.getString("name"),
                rs.getBigDecimal("grams_per_portion"),
                rs.getBoolean("to_taste"),
                rs.getBoolean("staple")));
    }
}
