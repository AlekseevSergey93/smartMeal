package org.smart.meal.catalog;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.PreparedStatement;
import java.util.Set;
import java.util.UUID;

/**
 * Share of default shopping items that can be bought in an enabled store. Group repeated ingredients
 * like ShoppingListAggregator. A positive weight requires a convertible pack, otherwise one pack suffices.
 */
@Service
@Transactional
public class RecipeAvailabilityService {

    private static final String SQL = """
            WITH items AS (
                SELECT ri.recipe_id, ri.ingredient_id, coalesce(i.is_staple, false) AS staple,
                       bool_or(ri.grams_per_portion > 0) AS weighed
                FROM recipe_ingredient ri
                LEFT JOIN ingredient i ON i.id = ri.ingredient_id
                GROUP BY ri.recipe_id, ri.ingredient_id, i.is_staple,
                         CASE WHEN ri.ingredient_id IS NULL
                              THEN lower(trim(regexp_replace(ri.name, '[[:space:]]+', ' ', 'g'))) END
            ), scores AS (
                SELECT recipe_id, coalesce(trunc(avg(CASE
                           WHEN ingredient_id IS NULL THEN 0
                           WHEN weighed THEN (ingredient_id = ANY (?))::int
                           ELSE (ingredient_id = ANY (?))::int
                       END) FILTER (WHERE NOT staple), 3), 1) AS score
                FROM items GROUP BY recipe_id
            )
            UPDATE recipe r SET availability_score = s.score
            FROM scores s
            WHERE r.id = s.recipe_id AND r.availability_score IS DISTINCT FROM s.score
            """;

    private final JdbcTemplate jdbc;

    public RecipeAvailabilityService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Recalculates the score of every recipe with ingredient lines.
     *
     * @param availableIngredientIds ingredients with at least one product on sale
     * @param weighedIngredientIds ingredients with at least one pack convertible to grams
     * @return number of recipes whose score changed
     */
    public int updateScores(Set<UUID> availableIngredientIds, Set<UUID> weighedIngredientIds) {
        return jdbc.update(con -> {
            PreparedStatement statement = con.prepareStatement(SQL);
            statement.setArray(1, con.createArrayOf("uuid", weighedIngredientIds.toArray()));
            statement.setArray(2, con.createArrayOf("uuid", availableIngredientIds.toArray()));
            return statement;
        });
    }
}
