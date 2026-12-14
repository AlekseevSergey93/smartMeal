package org.smart.meal.catalog.importer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.smart.meal.catalog.domain.Recipe;
import org.smart.meal.catalog.domain.RecipeRepository;
import org.smart.meal.catalog.domain.RecipeStep;
import org.smart.meal.catalog.domain.RecipeText;
import org.smart.meal.i18n.AppLocale;
import org.smart.meal.i18n.TranslationService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Translates recipe titles, descriptions and steps from the source locale into the other supported
 * locales. Translation (and its caching) is delegated to the i18n module; texts the engine cannot
 * translate are left untranslated and the API falls back to the source language.
 */
@Component
public class RecipeTranslator {

    private static final Logger log = LoggerFactory.getLogger(RecipeTranslator.class);

    private final JdbcTemplate jdbc;
    private final RecipeRepository recipes;
    private final TranslationService translations;
    private final TransactionTemplate transactions;

    public RecipeTranslator(JdbcTemplate jdbc, RecipeRepository recipes, TranslationService translations,
                            TransactionTemplate transactions) {
        this.jdbc = jdbc;
        this.recipes = recipes;
        this.translations = translations;
        this.transactions = transactions;
    }

    public Report translateMissing() {
        int translated = 0;
        int untranslated = 0;
        for (AppLocale target : AppLocale.userFacing()) {
            List<UUID> ids = jdbc.queryForList("""
                    SELECT r.id FROM recipe r
                    WHERE r.source_locale <> ?
                      AND NOT EXISTS (SELECT 1 FROM recipe_i18n t WHERE t.recipe_id = r.id AND t.locale = ?)
                    ORDER BY r.created_at
                    """, UUID.class, target.code(), target.code());
            for (UUID id : ids) {
                // the translation engine is called outside of a database transaction
                SourceTexts source = transactions.execute(tx -> sourceTexts(recipes.findById(id).orElseThrow()));
                List<Optional<String>> result = translations.translate(source.texts(), source.locale(), target);
                if (result.get(0).isEmpty()) {
                    untranslated++;
                    continue;
                }
                transactions.executeWithoutResult(tx -> apply(recipes.findById(id).orElseThrow(), target, result));
                translated++;
            }
        }
        Report report = new Report(translated, untranslated);
        log.info("Recipe translation finished: {}", report);
        return report;
    }

    /** Title, description, then step texts in step order. */
    private static SourceTexts sourceTexts(Recipe recipe) {
        AppLocale source = recipe.sourceLocale();
        RecipeText text = recipe.text(source).orElseThrow();
        List<String> texts = new ArrayList<>();
        texts.add(text.getTitle());
        texts.add(text.getDescription());
        for (RecipeStep step : recipe.getSteps()) {
            texts.add(step.text(source).orElse(null));
        }
        return new SourceTexts(source, texts);
    }

    private static void apply(Recipe recipe, AppLocale target, List<Optional<String>> result) {
        recipe.putTranslation(target, result.get(0).orElseThrow(), result.get(1).orElse(null));
        List<RecipeStep> steps = recipe.getSteps();
        for (int i = 0; i < steps.size() && i + 2 < result.size(); i++) {
            Optional<String> stepText = result.get(i + 2);
            if (stepText.isPresent()) {
                steps.get(i).putText(target, stepText.get());
            }
        }
    }

    private record SourceTexts(AppLocale locale, List<String> texts) {
    }

    public record Report(int translated, int untranslated) {
    }
}
