package org.smart.meal.catalog;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.LoggerFactory;
import org.smart.meal.catalog.domain.IngredientRepository;
import org.smart.meal.catalog.domain.Recipe;
import org.smart.meal.catalog.domain.RecipeRepository;
import org.smart.meal.i18n.AppLocale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/** Internal JSON Lines snapshot for the static site. No HTTP endpoint or machine translation fallback. */
@Component
class PublicationExport implements ApplicationRunner {
    private final JdbcTemplate jdbc;
    private final RecipeRepository recipes;
    private final IngredientRepository ingredients;
    private final RecipeQueryService queries;
    private final ObjectMapper json;
    private final TransactionTemplate read;
    private final Path reports;
    private final Path images;
    private final boolean oneShot;

    PublicationExport(JdbcTemplate jdbc, RecipeRepository recipes, IngredientRepository ingredients,
                      RecipeQueryService queries, ObjectMapper json, PlatformTransactionManager transactions,
                      @Value("${smartmeal.catalog.import.report-dir}") Path reports,
                      @Value("${smartmeal.catalog.images.dir}") Path images,
                      @Value("${smartmeal.catalog.import.exit-on-completion:false}") boolean oneShot) {
        this.jdbc = jdbc;
        this.recipes = recipes;
        this.ingredients = ingredients;
        this.queries = queries;
        this.json = json;
        this.reports = reports;
        this.images = images.toAbsolutePath().normalize();
        this.oneShot = oneShot;
        read = new TransactionTemplate(transactions);
        read.setReadOnly(true);
        read.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        if (!args.containsOption("export-publication")) return;
        if (!oneShot || args.containsOption("smartmeal.catalog.import.stages")
                || args.containsOption("refresh-recipe-prices") || args.containsOption("rematch-products")
                || args.getOptionValues("export-publication").size() != 1) {
            throw new IllegalArgumentException("Use --export-publication=paired in a separate one-shot importer");
        }
        String scope = args.getOptionValues("export-publication").getFirst();
        int limit = "paired".equals(scope) ? Integer.MAX_VALUE : Integer.parseInt(scope);
        if (limit < 0) throw new IllegalArgumentException("Expected a non-negative publication limit");
        Files.createDirectories(reports);
        Path temporary = Files.createTempFile(reports, "publication-", ".part");
        int count = 0;
        try {
            try (var writer = Files.newBufferedWriter(temporary)) {
                UUID cursor = new UUID(0, 0);
                while (limit == 0 || count < limit) {
                    var ids = jdbc.query("""
                            SELECT r.id FROM recipe r
                            WHERE r.status='ACTIVE' AND r.duplicate_of IS NULL AND r.id > ?
                              AND (r.image_path IS NOT NULL OR EXISTS (
                                  SELECT FROM catalog_cover_search c WHERE c.recipe_id=r.id AND c.state='COMPLETED'))
                              AND (? OR EXISTS (SELECT FROM recipe_i18n t WHERE t.recipe_id=r.id AND t.locale='en'))
                            ORDER BY r.id LIMIT 100
                            """, (rs, n) -> rs.getObject(1, UUID.class), cursor, limit == 0);
                    if (ids.isEmpty()) break;
                    cursor = ids.getLast();
                    var batch = read.execute(tx -> load(ids, limit > 0));
                    for (var pair : batch) {
                        for (var card : pair) {
                            writer.write(json.writeValueAsString(card));
                            writer.newLine();
                        }
                        if (++count == limit) break;
                    }
                }
            }
            if (count == 0) throw new IllegalStateException("No publishable recipes, keeping previous snapshot");
            Files.move(temporary, reports.resolve("publication.jsonl"),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            LoggerFactory.getLogger(getClass()).info("Exported {} recipes for publication", count);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private List<List<RecipeDetails>> load(List<UUID> ids, boolean paired) {
        var batch = recipes.findAllById(ids);
        var ingredientIds = batch.stream().flatMap(r -> r.getIngredients().stream())
                .map(i -> i.getIngredientId()).filter(java.util.Objects::nonNull).distinct().toList();
        var names = ingredients.findAllById(ingredientIds).stream()
                .collect(Collectors.toMap(i -> i.getId(), i -> i.getNames()));
        var output = new ArrayList<List<RecipeDetails>>();
        batch.sort(Comparator.comparing(r -> r.getId().toString()));
        for (var recipe : batch) {
            if (recipe.getStatus() != RecipeStatus.ACTIVE || recipe.getDuplicateOf() != null
                    || recipe.getSteps().isEmpty() || recipe.getIngredients().isEmpty()) continue;
            var versions = new ArrayList<RecipeDetails>();
            for (var locale : AppLocale.userFacing()) {
                if (!complete(recipe, locale, names)) continue;
                var card = queries.get(recipe.getId(), locale);
                if (card.imageUrl() == null) continue;
                Path photo = images.resolve(card.imageUrl().substring("/media/".length())).normalize();
                if (photo.startsWith(images) && Files.isRegularFile(photo)) versions.add(card);
            }
            // Other user-facing translations can be added independently of the first RU/EN pair.
            if (paired ? hasVersion(versions, AppLocale.RU) && hasVersion(versions, AppLocale.EN)
                    : !versions.isEmpty()) output.add(versions);
        }
        return output;
    }

    private static boolean hasVersion(List<RecipeDetails> versions, AppLocale locale) {
        return versions.stream().anyMatch(card -> locale.code().equals(card.locale()));
    }

    private static boolean complete(Recipe recipe, AppLocale locale, Map<UUID, Map<String, String>> names) {
        return recipe.text(locale).filter(t -> !t.getTitle().isBlank()).isPresent()
                && recipe.getSteps().stream().allMatch(s -> s.text(locale).filter(t -> !t.isBlank()).isPresent())
                && recipe.getIngredients().stream().allMatch(i -> i.getIngredientId() != null
                        && !names.getOrDefault(i.getIngredientId(), Map.of()).getOrDefault(locale.code(), "").isBlank());
    }
}
