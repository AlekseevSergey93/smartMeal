package org.smart.meal.catalog.importer;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.smart.meal.catalog.RecipeSource;
import org.smart.meal.catalog.domain.Ingredient;
import org.smart.meal.catalog.domain.RawRecipe;
import org.smart.meal.catalog.domain.RawRecipeRepository;
import org.smart.meal.catalog.domain.Recipe;
import org.smart.meal.catalog.domain.RecipeContent;
import org.smart.meal.catalog.domain.RecipeRepository;
import org.smart.meal.catalog.enrichment.RecipeRecalculator;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Turns raw recipes (stored JSON-LD) into recipes: parse → ingredient lines → matching → grams →
 * nutrition/tags/status. Recipes are upserted by source URL, so re-parsing updates them in place.
 * Each raw recipe is processed in its own transaction; a failure marks only that raw recipe.
 */
@Component
public class RawRecipeImporter {

    private static final Logger log = LoggerFactory.getLogger(RawRecipeImporter.class);
    private static final int TOP_UNMATCHED = 30;

    private final RawRecipeRepository rawRecipes;
    private final RecipeRepository recipes;
    private final JsonLdRecipeParser parser;
    private final RecipeContentFactory contentFactory;
    private final RecipeRecalculator recalculator;
    private final Map<RecipeSource, RecipeSourceAdapter> adapters;
    private final TransactionTemplate transactions;
    private final ObjectMapper objectMapper;

    public RawRecipeImporter(RawRecipeRepository rawRecipes, RecipeRepository recipes, JsonLdRecipeParser parser,
                             RecipeContentFactory contentFactory, RecipeRecalculator recalculator,
                             List<RecipeSourceAdapter> adapters, TransactionTemplate transactions,
                             ObjectMapper objectMapper) {
        this.rawRecipes = rawRecipes;
        this.recipes = recipes;
        this.parser = parser;
        this.contentFactory = contentFactory;
        this.recalculator = recalculator;
        this.adapters = adapters.stream().collect(Collectors.toMap(RecipeSourceAdapter::source, Function.identity()));
        this.transactions = transactions;
        this.objectMapper = objectMapper;
    }

    /**
     * @param reparseAll also re-process already parsed and failed raw recipes
     */
    public ImportReport importRaw(boolean reparseAll) {
        EnumSet<RawRecipe.Status> statuses = reparseAll
                ? EnumSet.of(RawRecipe.Status.FETCHED, RawRecipe.Status.PARSED, RawRecipe.Status.PARSE_FAILED)
                : EnumSet.of(RawRecipe.Status.FETCHED);
        List<UUID> ids = rawRecipes.findIdsByStatusIn(statuses);

        Map<UUID, Ingredient> ingredientsById = recalculator.loadIngredients();
        IngredientMatcher matcher = new IngredientMatcher(ingredientsById.values());
        MatchingStats stats = new MatchingStats();
        int imported = 0;
        int failed = 0;

        for (UUID id : ids) {
            try {
                transactions.executeWithoutResult(tx -> importOne(id, matcher, ingredientsById, stats));
                imported++;
            } catch (RuntimeException e) {
                failed++;
                String error = e.getMessage() != null ? e.getMessage() : e.toString();
                log.debug("Raw recipe {} failed: {}", id, error);
                transactions.executeWithoutResult(tx -> rawRecipes.findById(id).ifPresent(r -> r.parseFailed(error)));
            }
        }
        ImportReport report = new ImportReport(ids.size(), imported, failed, stats.report(TOP_UNMATCHED));
        log.info("Recipe import finished: {}", report);
        return report;
    }

    private void importOne(UUID rawId, IngredientMatcher matcher, Map<UUID, Ingredient> ingredientsById,
                           MatchingStats stats) {
        RawRecipe raw = rawRecipes.findById(rawId).orElseThrow();
        RecipeSourceAdapter adapter = adapters.get(raw.getSource());
        if (adapter == null) {
            throw new RecipeParseException("No adapter for source " + raw.getSource());
        }
        ParsedRecipe parsed;
        try {
            parsed = parser.parse(objectMapper.readTree(raw.getPayload()));
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new RecipeParseException("Invalid JSON payload: " + e.getOriginalMessage());
        }
        RecipeContent content = contentFactory.create(parsed, adapter.locale(), matcher, stats);

        Recipe recipe = recipes.findBySourceUrl(raw.getUrl())
                .orElseGet(() -> Recipe.imported(adapter.recipeCode(raw.getUrl()), raw.getSource(), raw.getUrl(),
                        adapter.locale()));
        recipe.applyContent(content);
        recalculator.recalculate(recipe, ingredientsById);
        recipes.save(recipe);
        raw.parsed(recipe.getId());
    }

    public record ImportReport(int processed, int imported, int failed, MatchingStats.Report matching) {
    }
}
