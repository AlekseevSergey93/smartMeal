package org.smart.meal.catalog;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.PreparedStatement;
import java.util.Set;
import java.util.UUID;

/**
 * Availability score of recipes (FR-14): the share of ingredient lines that can be bought in Limassol.
 * Staples count as available ("check at home"), lines not matched with a canonical ingredient do not.
 */
@Service
@Transactional
public class RecipeAvailabilityService {

    private static final String SQL = """
            UPDATE recipe r SET availability_score = s.score
            FROM (SELECT ri.recipe_id,
                         ROUND(COUNT(*) FILTER (WHERE COALESCE(i.is_staple, FALSE) OR ri.ingredient_id = ANY (?))::numeric
                               / COUNT(*), 3) AS score
                  FROM recipe_ingredient ri
                  LEFT JOIN ingredient i ON i.id = ri.ingredient_id
                  GROUP BY ri.recipe_id) s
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
     * @return number of recipes whose score changed
     */
    public int updateScores(Set<UUID> availableIngredientIds) {
        return jdbc.update(con -> {
            PreparedStatement statement = con.prepareStatement(SQL);
            statement.setArray(1, con.createArrayOf("uuid", availableIngredientIds.toArray()));
            return statement;
        });
    }
}
