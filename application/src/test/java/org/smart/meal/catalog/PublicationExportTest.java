package org.smart.meal.catalog;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.smart.meal.TestcontainersConfiguration;
import org.smart.meal.catalog.domain.IngredientRepository;
import org.smart.meal.catalog.domain.RecipeRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class PublicationExportTest {
    @Autowired EntityManager entities;
    @Autowired JdbcTemplate jdbc;
    @Autowired RecipeRepository recipes;
    @Autowired IngredientRepository ingredients;
    @Autowired RecipeQueryService queries;
    @Autowired PlatformTransactionManager transactions;
    @Autowired ObjectMapper json;

    @Test
    void exportsOnlyCompleteTranslationsAndPreservesLastSnapshotOnFailure(@TempDir Path temp) throws Exception {
        var exporter = new PublicationExport(jdbc, recipes, ingredients, queries, json, transactions, temp, temp, true);
        var paired = new DefaultApplicationArguments("--export-publication=1");
        UUID id = UUID.randomUUID();
        UUID step = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO recipe(id,code,meal_category,servings,source,source_url,source_locale,
                  image_path,status,created_at,updated_at)
                VALUES (?, 'test_publication', 'SOUP', 2, 'EDA_RU','https://example.org/soup',
                        'ru','cover.webp','ACTIVE',now(),now())
                """, id);
        jdbc.update("INSERT INTO recipe_i18n(recipe_id,locale,title) VALUES (?,'ru','Суп'),(?,'en','Soup')", id, id);
        jdbc.update("""
                INSERT INTO recipe_ingredient(recipe_id,position,ingredient_id,name,quantity,unit,original_text)
                SELECT ?,0,id,'garlic',2,'G','garlic' FROM ingredient WHERE code='garlic'
                """, id);
        jdbc.update("INSERT INTO recipe_step(id,recipe_id,number) VALUES (?,?,1)", step, id);
        jdbc.update("INSERT INTO recipe_step_i18n VALUES (?,'ru','Смешать')", step);
        Path snapshot = temp.resolve("publication.jsonl");
        Files.writeString(temp.resolve("cover.webp"), "sample");
        assertThatThrownBy(() -> exporter.run(paired)).isInstanceOf(IllegalStateException.class);
        exporter.run(new DefaultApplicationArguments("--export-publication=0"));
        assertThat(Files.readAllLines(snapshot)).hasSize(1);
        jdbc.update("INSERT INTO recipe_step_i18n VALUES (?,'en','Mix')", step);
        entities.clear();
        exporter.run(new DefaultApplicationArguments("--export-publication=paired"));
        var rows = Files.readAllLines(snapshot);
        assertThat(rows).hasSize(2);
        var english = json.readTree(rows.getFirst());
        assertThat(english.path("locale").asText()).isEqualTo("en");
        assertThat(json.readTree(rows.getLast()).path("locale").asText()).isEqualTo("ru");
        exporter.run(paired);
        assertThat(Files.readAllLines(snapshot)).isEqualTo(rows);
        assertThat(english.at("/ingredients/0/quantity").asInt()).isEqualTo(1);
        assertThat(english.at("/steps/0/text").asText()).isEqualTo("Mix");
        Files.delete(temp.resolve("cover.webp"));
        assertThatThrownBy(() -> exporter.run(paired)).isInstanceOf(IllegalStateException.class);
        assertThat(Files.readAllLines(snapshot)).isEqualTo(rows);
    }
}
