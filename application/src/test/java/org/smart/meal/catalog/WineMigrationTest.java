package org.smart.meal.catalog;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.smart.meal.TestRecipes;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class WineMigrationTest {
    @Test
    void splitsExistingLinesAndPreservesExclusionsAndQuantities() {
        try (var db = new PostgreSQLContainer<>("postgres:17")) {
            db.start();
            var data = new DriverManagerDataSource(db.getJdbcUrl(), db.getUsername(), db.getPassword());
            Flyway.configure().dataSource(data).target("34").load().migrate();
            var jdbc = new JdbcTemplate(data);
            UUID user = UUID.randomUUID();
            jdbc.update("INSERT INTO users (id,email,password_hash,created_at,updated_at) VALUES (?, 'test@example.com','test',now(),now())", user);
            jdbc.update("INSERT INTO user_preference VALUES (?,3,2,3,now())", user);
            jdbc.update("INSERT INTO user_excluded_ingredient_category VALUES (?, 'OTHER')", user);
            jdbc.update("INSERT INTO user_excluded_ingredient SELECT ?,id FROM ingredient WHERE code IN ('wine','herring')", user);
            UUID recipe = new TestRecipes(jdbc).recipe("MAIN", 400).insert();
            var names = new String[]{"Белое сухое вино", "Сухое красное вино", "Красное сладкое вино",
                    "Сельдь в красном винном соусе", "Просекко", "Белое сухое игристое вино", "Вино",
                    "Красный винный соус"};
            for (int i = 0; i < names.length; i++) {
                jdbc.update("""
                        INSERT INTO recipe_ingredient (recipe_id, position, ingredient_id, name, original_text, grams_per_portion)
                        SELECT ?, ?, id, ?, ?, 123.45 FROM ingredient WHERE code='wine'
                        """, recipe, i, names[i], names[i]);
            }
            Flyway.configure().dataSource(data).target("35").load().migrate();
            assertThat(jdbc.queryForList("""
                    SELECT i.code FROM recipe_ingredient r JOIN ingredient i ON r.ingredient_id=i.id
                    JOIN user_excluded_ingredient x ON x.ingredient_id=i.id AND x.user_id=?
                    WHERE recipe_id=? AND grams_per_portion=123.45 ORDER BY position
                    """, String.class, user, recipe)).containsExactly("wine_white_dry", "wine_red_dry", "wine_red_sweet",
                    "herring_wine_sauce", "wine_sparkling", "wine_sparkling", "wine", "wine_sauce");
            assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM ingredient
                    WHERE code IN ('wine_sauce','cider_alcohol_free','bitter_alcohol_free')
                      AND category='OTHER' AND fdc_id IS NULL AND fdc_query IS NULL
                    """, Integer.class)).isEqualTo(3);
            assertThat(jdbc.queryForList("SELECT category FROM user_excluded_ingredient_category WHERE user_id=?",
                    String.class, user)).containsExactlyInAnyOrder("OTHER", "ALCOHOL");
            assertThat(jdbc.queryForObject("SELECT wine_tier FROM user_preference WHERE user_id=?", String.class, user))
                    .isEqualTo("STANDARD");
            assertThat(jdbc.queryForList("SELECT recipe_id FROM recipe_recalculation", UUID.class)).contains(recipe);
        }
    }
}
