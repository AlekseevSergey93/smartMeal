package org.smart.meal.catalog.enrichment;

import org.smart.meal.catalog.Allergen;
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
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Computed recipe data: tags (docs/domain/tags.md), allergens and status.
 * Diet tags and GLUTEN_FREE are only assigned when every ingredient line is matched: an unmatched
 * line could be anything, so claiming "vegan" or "gluten-free" would be unsafe.
 */
public class RecipeRules {

    private static final BigDecimal KCAL_PER_G_PROTEIN = BigDecimal.valueOf(4);
    private static final BigDecimal KCAL_PER_G_CARBS = BigDecimal.valueOf(4);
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
        if (allLinesMatched) {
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
     * ACTIVE when data is complete and kcal agree with the source; NEEDS_REVIEW when the calculated
     * kcal differ from the source by more than the threshold; IMPORTED when data is incomplete.
     */
    public RecipeStatus status(Recipe recipe, boolean allLinesMatched, NutritionFacts portion) {
        if (!allLinesMatched || portion == null || recipe.getMealCategory() == null) {
            return RecipeStatus.IMPORTED;
        }
        BigDecimal source = recipe.getSourceKcal();
        if (source != null && source.signum() > 0) {
            BigDecimal deviation = portion.kcal().subtract(source).abs().divide(source, 4, RoundingMode.HALF_UP);
            if (deviation.compareTo(properties.maxKcalDeviation()) > 0) {
                return RecipeStatus.NEEDS_REVIEW;
            }
        }
        return RecipeStatus.ACTIVE;
    }

    public static boolean allLinesMatched(List<RecipeIngredient> lines) {
        return !lines.isEmpty() && lines.stream().allMatch(RecipeIngredient::isMatched);
    }

    private static BigDecimal share(BigDecimal grams, BigDecimal kcalPerGram, BigDecimal kcal) {
        return grams.multiply(kcalPerGram).divide(Objects.requireNonNull(kcal), 4, RoundingMode.HALF_UP);
    }
}
