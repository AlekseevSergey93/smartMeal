package org.smart.meal.catalog.enrichment;

import org.smart.meal.catalog.Allergen;
import org.smart.meal.catalog.IngredientCategory;
import org.smart.meal.catalog.MealCategory;
import org.smart.meal.catalog.RecipeStatus;
import org.smart.meal.catalog.Tag;
import org.smart.meal.catalog.domain.Diet;
import org.smart.meal.catalog.domain.Ingredient;
import org.smart.meal.catalog.domain.Recipe;
import org.smart.meal.catalog.domain.RecipeIngredient;
import org.smart.meal.nutrition.NutritionFacts;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Computed recipe data: tags (docs/domain/tags.md), allergens and status.
 * Diet tags and GLUTEN_FREE are only assigned when every ingredient line is matched: an unmatched
 * line could be anything, so claiming "vegan" or "gluten-free" would be unsafe.
 */
public class RecipeRules {

    private static final BigDecimal KCAL_PER_G_PROTEIN = BigDecimal.valueOf(4);
    private static final BigDecimal KCAL_PER_G_CARBS = BigDecimal.valueOf(4);
    private static final BigDecimal REVIEW_PORTION_KCAL = BigDecimal.valueOf(4000);
    private static final BigDecimal REVIEW_PORTION_GRAMS = BigDecimal.valueOf(2000);
    private static final BigDecimal REVIEW_SINGLE_FOOD_GRAMS = BigDecimal.valueOf(1000);
    private static final BigDecimal REVIEW_OIL_GRAMS = BigDecimal.valueOf(100);
    private static final Pattern HEALTHY_KEYWORDS =
            Pattern.compile("полезн|здоров|диетическ|\\bпп\\b|healthy|low-calorie|low calorie");

    private final CatalogRulesProperties properties;

    public RecipeRules(CatalogRulesProperties properties) {
        this.properties = properties;
    }

    public Set<Tag> tags(Recipe recipe, List<Ingredient> matched, boolean allLinesMatched, NutritionFacts portion) {
        Set<Tag> tags = EnumSet.noneOf(Tag.class);
        if (recipe.getCookTimeMin() != null && recipe.getCookTimeMin() <= properties.quickMaxMinutes()) {
            tags.add(Tag.QUICK);
        }
        if (recipe.getSourceKeywords() != null
                && HEALTHY_KEYWORDS.matcher(recipe.getSourceKeywords().toLowerCase(Locale.ROOT)).find()) {
            tags.add(Tag.HEALTHY);
        }
        if (allLinesMatched && !hasCompositionGap(recipe, portion)) {
            if (matched.stream().allMatch(i -> i.getDiet() == Diet.VEGAN)) {
                tags.add(Tag.VEGAN);
            }
            if (matched.stream().noneMatch(i -> i.getDiet() == Diet.NON_VEGETARIAN)) {
                tags.add(Tag.VEGETARIAN);
            }
            if (matched.stream().noneMatch(i -> i.getAllergens().contains(Allergen.GLUTEN))) {
                tags.add(Tag.GLUTEN_FREE);
            }
        }
        if (portion != null) {
            if (portion.carbs().compareTo(properties.ketoMaxCarbsG()) <= 0) {
                tags.add(Tag.KETO);
            }
            if (portion.kcal().signum() > 0) {
                BigDecimal proteinShare = share(portion.protein(), KCAL_PER_G_PROTEIN, portion.kcal());
                BigDecimal carbsShare = share(portion.carbs(), KCAL_PER_G_CARBS, portion.kcal());
                if (proteinShare.compareTo(properties.highProteinMinShare()) >= 0) {
                    tags.add(Tag.HIGH_PROTEIN);
                }
                if (carbsShare.compareTo(properties.lowCarbMaxShare()) <= 0) {
                    tags.add(Tag.LOW_CARB);
                }
            }
        }
        return tags;
    }

    public static Set<Allergen> allergens(Collection<Ingredient> matched) {
        Set<Allergen> allergens = EnumSet.noneOf(Allergen.class);
        matched.forEach(i -> allergens.addAll(i.getAllergens()));
        return allergens;
    }

    /**
     * Completeness comes first. The source may have calculated kcal from the same mistaken units,
     * so a close match alone cannot validate a suspicious amount.
     */
    public RecipeStatus status(Recipe recipe, boolean allLinesMatched, NutritionFacts portion) {
        if (!allLinesMatched || portion == null || recipe.getMealCategory() == null) {
            return RecipeStatus.IMPORTED;
        }
        if (exceedsKcalDeviation(recipe, portion) || needsReview(recipe, portion)) {
            return RecipeStatus.NEEDS_REVIEW;
        }
        return RecipeStatus.ACTIVE;
    }

    /** Called only after every weighted line in a complete recipe has an FDC value. */
    RecipeStatus usdaStatus(Recipe recipe, NutritionFacts portion, Map<UUID, Ingredient> ingredients) {
        if (needsReview(recipe, portion) || portion.kcal().signum() <= 0
                || portion.kcal().compareTo(REVIEW_PORTION_KCAL) >= 0) {
            return RecipeStatus.NEEDS_REVIEW;
        }
        // FDC cannot verify yield, piece weights, or the share of frying oil actually consumed.
        boolean meal = MealCategory.STANDALONE.contains(recipe.getMealCategory());
        BigDecimal grams = BigDecimal.ZERO;
        BigDecimal oil = BigDecimal.ZERO;
        for (RecipeIngredient line : recipe.getIngredients()) {
            BigDecimal weight = line.getGramsPerPortion();
            if (weight == null || weight.signum() == 0) {
                continue;
            }
            if (meal && weight.compareTo(REVIEW_SINGLE_FOOD_GRAMS) >= 0) {
                return RecipeStatus.NEEDS_REVIEW;
            }
            if (meal && ingredients.get(line.getIngredientId()).getCategory() == IngredientCategory.OIL) {
                oil = oil.add(weight);
            }
            grams = grams.add(weight);
        }
        return grams.compareTo(BigDecimal.ONE) < 0 || grams.compareTo(REVIEW_PORTION_GRAMS) >= 0
                || oil.compareTo(REVIEW_OIL_GRAMS) >= 0 ? RecipeStatus.NEEDS_REVIEW : RecipeStatus.ACTIVE;
    }

    private static boolean needsReview(Recipe recipe, NutritionFacts portion) {
        return hasCompositionGap(recipe, portion)
                || recipe.getIngredients().stream().anyMatch(RecipeRules::needsQuantityReview);
    }

    boolean exceedsKcalDeviation(Recipe recipe, NutritionFacts portion) {
        BigDecimal source = recipe.getSourceKcal();
        return source != null && source.signum() > 0
                && portion.kcal().subtract(source).abs().compareTo(source.multiply(properties.maxKcalDeviation())) > 0;
    }

    private static boolean hasCompositionGap(Recipe recipe, NutritionFacts portion) {
        return ReviewedRecipeGaps.unresolved(recipe)
                || (portion != null && portion.kcal().signum() <= 0 && recipe.getMealCategory() != null
                && MealCategory.STANDALONE.contains(recipe.getMealCategory()));
    }

    /** Keep source amounts for shopping. Never infer a replacement unit or a fraction of oil absorbed. */
    private static boolean needsQuantityReview(RecipeIngredient line) {
        if ("Масло для фритюра".equalsIgnoreCase(line.getName())) {
            return true;
        }
        BigDecimal quantity = line.getQuantity();
        BigDecimal grams = line.getGramsPerPortion();
        if (quantity == null || grams == null || line.getUnit() == null) {
            return false;
        }
        // Check both the batch and one serving to allow large batches with reasonable portions.
        return switch (line.getUnit()) {
            case KG, L -> quantity.compareTo(BigDecimal.TEN) >= 0 && grams.compareTo(BigDecimal.valueOf(2000)) >= 0;
            case CAN, GLASS -> quantity.compareTo(BigDecimal.valueOf(30)) >= 0
                    && grams.compareTo(BigDecimal.valueOf(1000)) >= 0;
            case PIECE, HEAD, SLICE, TBSP -> quantity.compareTo(BigDecimal.valueOf(100)) >= 0
                    && grams.compareTo(BigDecimal.valueOf(1000)) >= 0;
            default -> false;
        };
    }

    public static boolean allLinesMatched(List<RecipeIngredient> lines) {
        return !lines.isEmpty() && lines.stream().allMatch(RecipeIngredient::isMatched);
    }

    private static BigDecimal share(BigDecimal grams, BigDecimal kcalPerGram, BigDecimal kcal) {
        return grams.multiply(kcalPerGram).divide(Objects.requireNonNull(kcal), 4, RoundingMode.HALF_UP);
    }
}
