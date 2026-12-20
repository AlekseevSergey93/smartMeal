package org.smart.meal.catalog;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

/**
 * Recipes that can be planned (see docs/domain/recipe.md, "Правила"): {@code ACTIVE}, canonical
 * (not a duplicate), with a meal category and calculated nutrition, matching the user's restrictions.
 * <p>
 * Filtering is done in one SQL query so the planner can load the whole candidate set into memory
 * once per request instead of querying per slot.
 */
@Service
@Transactional(readOnly = true)
public class RecipeCandidateQuery {

    private static final String BASE_SQL = """
            SELECT r.id, r.meal_category, r.cuisine_code,
                   r.kcal_portion, r.protein_portion, r.fat_portion, r.carbs_portion, r.fiber_portion
            FROM recipe r
            WHERE r.status = 'ACTIVE'
              AND r.duplicate_of IS NULL
              AND r.meal_category IN (:categories)
              AND r.kcal_portion > 0
              AND r.protein_portion IS NOT NULL AND r.fat_portion IS NOT NULL AND r.carbs_portion IS NOT NULL
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public RecipeCandidateQuery(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<RecipeCandidate> find(RecipeCandidateFilter filter) {
        StringBuilder sql = new StringBuilder(BASE_SQL);
        EnumSet<MealCategory> categories = EnumSet.copyOf(MealCategory.STANDALONE);
        if (!filter.categories().isEmpty()) {
            categories.retainAll(filter.categories());
            if (categories.isEmpty()) {
                return List.of();
            }
        }
        MapSqlParameterSource params = new MapSqlParameterSource("categories", names(categories));

        if (filter.minAvailability() != null) {
            sql.append(" AND (r.availability_score IS NULL OR r.availability_score >= :minAvailability)");
            params.addValue("minAvailability", filter.minAvailability());
        }
        if (!filter.recipeIds().isEmpty()) {
            sql.append(" AND r.id IN (:recipeIds)");
            params.addValue("recipeIds", List.copyOf(filter.recipeIds()));
        }
        if (!filter.cuisines().isEmpty()) {
            sql.append(" AND r.cuisine_code IN (:cuisines)");
            params.addValue("cuisines", names(filter.cuisines()));
        }
        if (!filter.excludedAllergens().isEmpty()) {
            sql.append("""
                     AND NOT EXISTS (SELECT 1 FROM recipe_allergen ra
                                     WHERE ra.recipe_id = r.id AND ra.allergen IN (:allergens))""");
            params.addValue("allergens", names(filter.excludedAllergens()));
        }
        if (!filter.excludedIngredientIds().isEmpty()) {
            sql.append("""
                     AND NOT EXISTS (SELECT 1 FROM recipe_ingredient ri
                                     WHERE ri.recipe_id = r.id AND ri.ingredient_id IN (:ingredientIds))""");
            params.addValue("ingredientIds", List.copyOf(filter.excludedIngredientIds()));
        }
        if (!filter.excludedIngredientCategories().isEmpty()) {
            sql.append("""
                     AND NOT EXISTS (SELECT 1 FROM recipe_ingredient ri JOIN ingredient i ON i.id = ri.ingredient_id
                                     WHERE ri.recipe_id = r.id AND i.category IN (:ingredientCategories))""");
            params.addValue("ingredientCategories", names(filter.excludedIngredientCategories()));
        }
        sql.append(" ORDER BY r.id");

        return jdbc.query(sql.toString(), params, (rs, row) -> new RecipeCandidate(
                rs.getObject("id", UUID.class),
                MealCategory.valueOf(rs.getString("meal_category")),
                rs.getString("cuisine_code") == null ? null : Cuisine.valueOf(rs.getString("cuisine_code")),
                new PortionNutrition(
                        rs.getBigDecimal("kcal_portion"),
                        rs.getBigDecimal("protein_portion"),
                        rs.getBigDecimal("fat_portion"),
                        rs.getBigDecimal("carbs_portion"),
                        rs.getBigDecimal("fiber_portion"))));
    }

    private static List<String> names(Collection<? extends Enum<?>> values) {
        return values.stream().map(Enum::name).toList();
    }
}
