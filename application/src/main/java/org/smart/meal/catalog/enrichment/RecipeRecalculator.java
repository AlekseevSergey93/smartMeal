package org.smart.meal.catalog.enrichment;

import org.hibernate.Hibernate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.smart.meal.catalog.RecipeStatus;
import org.smart.meal.catalog.domain.Ingredient;
import org.smart.meal.catalog.domain.IngredientRepository;
import org.smart.meal.catalog.domain.Recipe;
import org.smart.meal.catalog.domain.RecipeIngredient;
import org.smart.meal.catalog.domain.RecipeRepository;
import org.smart.meal.nutrition.NutritionFacts;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Recalculates nutrition per portion, tags, allergens and status of recipes. */
@Component
public class RecipeRecalculator {

    private static final Logger log = LoggerFactory.getLogger(RecipeRecalculator.class);

    private final RecipeRules rules;
    private final IngredientRepository ingredients;
    private final RecipeRepository recipes;
    private final TransactionTemplate transactions;

    public RecipeRecalculator(CatalogRulesProperties properties, IngredientRepository ingredients,
                              RecipeRepository recipes, TransactionTemplate transactions) {
        this.rules = new RecipeRules(properties);
        this.ingredients = ingredients;
        this.recipes = recipes;
        this.transactions = transactions;
    }

    /** Applies computed data to a recipe; {@code ingredientsById} must contain its matched ingredients. */
    public void recalculate(Recipe recipe, Map<UUID, Ingredient> ingredientsById) {
        List<RecipeIngredient> lines = recipe.getIngredients();
        List<Ingredient> matched = lines.stream()
                .map(RecipeIngredient::getIngredientId)
                .filter(Objects::nonNull)
                .distinct()
                .map(ingredientsById::get)
                .filter(Objects::nonNull)
                .toList();
        boolean allMatched = RecipeRules.allLinesMatched(lines);
        NutritionFacts portion = RecipeNutritionCalculator.perPortion(lines, ingredientsById).orElse(null);
        // Always start from the dictionary. Comparing yesterday's replacement to the source could
        // reverse the decision on the next RECALCULATE.
        RecipeStatus status = rules.status(recipe, allMatched, portion);
        boolean usdaRecalculated = false;
        // The unresolved parent has no meaningful nutrition until dry/cooked/canned is established.
        if (matched.stream().anyMatch(i -> "chickpeas".equals(i.getCode()))) {
            status = RecipeStatus.NEEDS_REVIEW;
        } else if (status == RecipeStatus.NEEDS_REVIEW && rules.exceedsKcalDeviation(recipe, portion)) {
            var usda = RecipeNutritionCalculator.usdaPerPortion(lines, ingredientsById);
            if (usda.isPresent()) {
                portion = usda.get();
                usdaRecalculated = true;
                status = rules.usdaStatus(recipe, portion, ingredientsById);
            }
        }
        recipe.applyCalculation(
                portion, usdaRecalculated,
                rules.tags(recipe, matched, allMatched, portion),
                RecipeRules.allergens(matched),
                status);
    }

    /** Recalculates all recipes, one transaction per recipe. Returns the number of recipes per status. */
    public Map<RecipeStatus, Integer> recalculateAll() {
        Map<UUID, Ingredient> ingredientsById = loadIngredients();
        Map<RecipeStatus, Integer> statuses = new EnumMap<>(RecipeStatus.class);
        for (UUID id : recipes.findAllIds()) {
            RecipeStatus status = transactions.execute(tx -> {
                Recipe recipe = recipes.findById(id).orElseThrow();
                recalculate(recipe, ingredientsById);
                return recipe.getStatus();
            });
            statuses.merge(status, 1, Integer::sum);
        }
        log.info("Recalculated recipes by status: {}", statuses);
        return statuses;
    }

    /**
     * Loads all canonical ingredients (a small dictionary) with their collections initialized, so they
     * can be used outside of the loading transaction.
     */
    public Map<UUID, Ingredient> loadIngredients() {
        return transactions.execute(tx -> {
            List<Ingredient> all = ingredients.findAll();
            all.forEach(i -> {
                Hibernate.initialize(i.getNames());
                Hibernate.initialize(i.getAliases());
                Hibernate.initialize(i.getAllergens());
                Hibernate.initialize(i.getUnitWeights());
            });
            return all.stream().collect(Collectors.toMap(Ingredient::getId, Function.identity()));
        });
    }
}
