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

import java.nio.file.Path;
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
    private final Map<RecipeSource, RecipeSourceParser> parsers;
    private final TransactionTemplate transactions;
    private final ObjectMapper objectMapper;

    public RawRecipeImporter(RawRecipeRepository rawRecipes, RecipeRepository recipes, JsonLdRecipeParser parser,
                             RecipeContentFactory contentFactory, RecipeRecalculator recalculator,
                             List<RecipeSourceParser> parsers, TransactionTemplate transactions,
                             ObjectMapper objectMapper) {
        this.rawRecipes = rawRecipes;
        this.recipes = recipes;
        this.parser = parser;
        this.contentFactory = contentFactory;
        this.recalculator = recalculator;
        this.parsers = parsers.stream().collect(Collectors.toMap(RecipeSourceParser::source, Function.identity()));
        this.transactions = transactions;
        this.objectMapper = objectMapper;
    }

    /**
     * @param reparseAll also re-process already parsed and failed raw recipes
     */
    public ImportReport importRaw(List<RecipeSource> sources, boolean reparseAll) {
        EnumSet<RawRecipe.Status> statuses = reparseAll
                ? EnumSet.of(RawRecipe.Status.FETCHED, RawRecipe.Status.PARSED, RawRecipe.Status.PARSE_FAILED)
                : EnumSet.of(RawRecipe.Status.FETCHED);
        List<UUID> ids = rawRecipes.findIdsForParsing(sources, statuses);

        Batch batch = newBatch();
        ids.forEach(batch::accept);
        return batch.report();
    }

    Batch newBatch() {
        return new Batch();
    }

    /** Reuse one ingredient dictionary while committing each recipe before requesting the next page. */
    final class Batch {
        private final Map<UUID, Ingredient> ingredientsById = recalculator.loadIngredients();
        private final IngredientMatcher matcher = new IngredientMatcher(ingredientsById.values());
        private final MatchingStats stats = new MatchingStats();
        private int imported;
        private int failed;

        boolean accept(UUID id) {
            try {
                transactions.executeWithoutResult(tx -> importOne(id, matcher, ingredientsById, stats));
                imported++;
                return true;
            } catch (RuntimeException e) {
                failed++;
                String error = e.getMessage() != null ? e.getMessage() : e.toString();
                log.warn("Raw recipe {} failed: {}", id, error);
                transactions.executeWithoutResult(tx -> rawRecipes.findById(id).ifPresent(r -> r.parseFailed(error)));
                return false;
            }
        }

        ImportReport report() {
            ImportReport report = new ImportReport(imported + failed, imported, failed, stats.report(TOP_UNMATCHED));
            log.info("Recipe import finished: {}", report);
            return report;
        }
    }

    /**
     * Matches the ingredient lines of all downloaded raw recipes exactly as {@link #importRaw} does, without
     * changing recipes or raw recipes. Writes every unmatched name to {@code unmatchedCsv} and every matched
     * ingredient-unit pair without weight to {@code unweighedCsv}.
     */
    public ImportReport matchingReport(List<RecipeSource> sources, Path unmatchedCsv, Path unweighedCsv) {
        List<UUID> ids = rawRecipes.findIdsForParsing(sources,
                EnumSet.of(RawRecipe.Status.FETCHED, RawRecipe.Status.PARSED, RawRecipe.Status.PARSE_FAILED));
        Map<UUID, Ingredient> ingredientsById = recalculator.loadIngredients();
        IngredientMatcher matcher = new IngredientMatcher(ingredientsById.values());
        MatchingStats stats = new MatchingStats();
        int reported = 0;
        int failed = 0;
        for (UUID id : ids) {
            try {
                RawRecipe raw = rawRecipes.findById(id).orElseThrow();
                parse(raw, matcher, stats);
                reported++;
            } catch (RuntimeException e) {
                // the same recipes fail in PARSE; they are counted, not reported
                failed++;
                log.debug("Raw recipe {} skipped in matching report: {}", id, e.getMessage());
            }
        }
        stats.writeUnmatchedCsv(unmatchedCsv);
        stats.writeUnweighedCsv(unweighedCsv);
        ImportReport report = new ImportReport(reported + failed, reported, failed, stats.report(TOP_UNMATCHED));
        log.info("Matching report written to {} and {}: {}", unmatchedCsv.toAbsolutePath(),
                unweighedCsv.toAbsolutePath(), report);
        return report;
    }

    private void importOne(UUID rawId, IngredientMatcher matcher, Map<UUID, Ingredient> ingredientsById,
                           MatchingStats stats) {
        RawRecipe raw = rawRecipes.findById(rawId).orElseThrow();
        Parsed parsed = parse(raw, matcher, stats);
        RecipeSourceParser sourceParser = parsed.sourceParser();
        RecipeContent content = RecipeTextFixes.apply(raw.getUrl(), parsed.content());

        Recipe recipe = recipes.findBySourceUrl(raw.getUrl())
                .orElseGet(() -> Recipe.imported(sourceParser.recipeCode(raw.getUrl()), raw.getSource(), raw.getUrl(),
                        sourceParser.locale()));
        recipe.applyContent(content);
        recalculator.recalculate(recipe, ingredientsById);
        recipes.save(recipe);
        raw.parsed(recipe.getId());
    }

    /** JSON-LD → parsed recipe → content with matched ingredient lines; nothing is stored. */
    private Parsed parse(RawRecipe raw, IngredientMatcher matcher, MatchingStats stats) {
        RecipeSourceParser sourceParser = parsers.get(raw.getSource());
        if (sourceParser == null) {
            throw new RecipeParseException("No sourceParser for source " + raw.getSource());
        }
        ParsedRecipe parsed;
        try {
            parsed = sourceParser.parse(objectMapper.readTree(raw.getPayload()), parser);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new RecipeParseException("Invalid JSON payload: " + e.getOriginalMessage());
        }
        return new Parsed(sourceParser, contentFactory.create(parsed, sourceParser.locale(), matcher, stats, raw.getUrl()));
    }

    private record Parsed(RecipeSourceParser sourceParser, RecipeContent content) {
    }

    public record ImportReport(int processed, int imported, int failed, MatchingStats.Report matching) {
    }
}
