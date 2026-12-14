package org.smart.meal.catalog.enrichment;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.smart.meal.catalog.domain.Ingredient;
import org.smart.meal.catalog.domain.IngredientRepository;
import org.smart.meal.nutrition.FoodDataUnavailableException;
import org.smart.meal.nutrition.FoodNutrients;
import org.smart.meal.nutrition.FoodNutrientsSource;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Fills missing ingredient nutrients from USDA FoodData Central: by {@code fdc_id} when set,
 * otherwise by searching {@code fdc_query} (or the EN name). Manually maintained nutrients are
 * never touched. Stops at the first unavailability of FDC (e.g. rate limit) to avoid partial noise.
 * HTTP calls are made outside of database transactions.
 */
@Component
public class IngredientNutrientImporter {

    private static final Logger log = LoggerFactory.getLogger(IngredientNutrientImporter.class);

    private final IngredientRepository ingredients;
    private final FoodNutrientsSource source;
    private final TransactionTemplate transactions;

    public IngredientNutrientImporter(IngredientRepository ingredients, FoodNutrientsSource source,
                                      TransactionTemplate transactions) {
        this.ingredients = ingredients;
        this.source = source;
        this.transactions = transactions;
    }

    public Report importMissing() {
        List<Lookup> lookups = transactions.execute(tx -> ingredients.findWithoutNutrients().stream()
                .map(i -> new Lookup(i.getId(), i.getCode(), i.getFdcId(), i.fdcSearchQuery()))
                .toList());

        int updated = 0;
        List<String> notFound = new ArrayList<>();
        String abortedBy = null;
        for (Lookup lookup : lookups) {
            Optional<FoodNutrients> food;
            try {
                food = lookup.fdcId() != null ? source.findById(lookup.fdcId()) : source.search(lookup.query());
            } catch (FoodDataUnavailableException e) {
                abortedBy = e.getMessage();
                log.warn("FDC import stopped at '{}': {}", lookup.code(), e.getMessage());
                break;
            }
            if (food.isEmpty()) {
                notFound.add(lookup.code());
                continue;
            }
            transactions.executeWithoutResult(tx -> {
                Ingredient ingredient = ingredients.findById(lookup.id()).orElseThrow();
                if (ingredient.nutrientsEditableByImport()) {
                    ingredient.applyFoodNutrients(food.get());
                }
            });
            updated++;
            log.debug("{} <- FDC {} '{}'", lookup.code(), food.get().sourceId(), food.get().description());
        }
        Report report = new Report(updated, notFound, abortedBy);
        log.info("Ingredient nutrients: {}", report);
        return report;
    }

    private record Lookup(UUID id, String code, String fdcId, String query) {
    }

    public record Report(int updated, List<String> notFound, String abortedBy) {
    }
}
