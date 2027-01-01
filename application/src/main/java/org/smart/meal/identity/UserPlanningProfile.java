package org.smart.meal.identity;

import org.smart.meal.catalog.Allergen;
import org.smart.meal.catalog.Cuisine;
import org.smart.meal.catalog.IngredientCategory;
import org.smart.meal.i18n.AppLocale;
import org.smart.meal.nutrition.NutritionTarget;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Everything the meal planner needs to know about a user. Read-only snapshot; collections are immutable.
 *
 * @param dailyTarget           calculated or manual daily target; {@code null} until the profile is
 *                              filled in or the target is set manually (see {@link #target()})
 * @param manualTarget          {@code true} if the target was set manually
 * @param allergies             recipes containing these allergens must be excluded
 * @param excludedIngredientIds catalog ingredient ids that must not appear in recipes
 * @param excludedIngredientCategories recipes with any ingredient of these groups must be excluded
 * @param cuisines              preferred cuisines, empty = any
 * @param maxStores             max number of stores in one purchase (optimization)
 * @param visitPenaltyEur       cost of visiting one more offline store (optimization)
 */
public record UserPlanningProfile(
        UUID userId,
        AppLocale locale,
        NutritionTarget dailyTarget,
        boolean manualTarget,
        Set<Allergen> allergies,
        Set<UUID> excludedIngredientIds,
        Set<IngredientCategory> excludedIngredientCategories,
        Set<Cuisine> cuisines,
        int mealsPerDay,
        int maxStores,
        BigDecimal visitPenaltyEur,
        WineTier wineTier
) {
    public static final int STORE_LIMIT = 5;

    public UserPlanningProfile {
        allergies = Set.copyOf(allergies);
        excludedIngredientIds = Set.copyOf(excludedIngredientIds);
        excludedIngredientCategories = Set.copyOf(excludedIngredientCategories);
        cuisines = Set.copyOf(cuisines);
    }

    public Optional<NutritionTarget> target() {
        return Optional.ofNullable(dailyTarget);
    }
}
