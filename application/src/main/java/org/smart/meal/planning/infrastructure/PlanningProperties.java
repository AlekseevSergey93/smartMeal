package org.smart.meal.planning.infrastructure;

import org.smart.meal.catalog.MealCategory;
import org.smart.meal.planning.MealSlot;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.math.BigDecimal;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Parameters of the menu generation (see docs/domain/meal-planning.md). Map entries missing in the
 * configuration fall back to the defaults below, so a single value can be overridden.
 *
 * @param slots              meals of the day and their share of the daily kcal, per meals per day
 *                           (1..6, the range allowed in the preferences); shares add up to 1
 * @param slotCategories     meal categories that can fill a slot (docs/domain/category.md)
 * @param tolerance          allowed deviations from the target
 * @param portion            allowed portion multipliers
 * @param weights            weights of the day score
 * @param candidatesPerDay   K: random days built per plan day
 * @param variantsPerDay     variants kept per day
 * @param maxSharedRecipes   max recipes two variants of a day may have in common
 * @param repeatIntervalDays a recipe is planned again no earlier than this many days later
 * @param minAvailability    min availability score of a recipe (not calculated yet = passes)
 * @param alternativesLimit  default number of replacement candidates
 */
@ConfigurationProperties(prefix = "smartmeal.planning")
public record PlanningProperties(
        Map<Integer, List<SlotShare>> slots,
        Map<MealSlot, Set<MealCategory>> slotCategories,
        @DefaultValue Tolerance tolerance,
        @DefaultValue Portion portion,
        @DefaultValue Weights weights,
        @DefaultValue("200") int candidatesPerDay,
        @DefaultValue("3") int variantsPerDay,
        @DefaultValue("1") int maxSharedRecipes,
        @DefaultValue("3") int repeatIntervalDays,
        @DefaultValue("0.8") BigDecimal minAvailability,
        @DefaultValue("10") int alternativesLimit
) {

    public static final int MAX_MEALS_PER_DAY = 6;

    private static final BigDecimal SHARE_EPSILON = new BigDecimal("0.001");

    private static final Map<Integer, List<SlotShare>> DEFAULT_SLOTS = Map.of(
            1, List.of(share(MealSlot.LUNCH, "1.0")),
            2, List.of(share(MealSlot.BREAKFAST, "0.40"), share(MealSlot.DINNER, "0.60")),
            3, List.of(share(MealSlot.BREAKFAST, "0.30"), share(MealSlot.LUNCH, "0.40"),
                    share(MealSlot.DINNER, "0.30")),
            4, List.of(share(MealSlot.BREAKFAST, "0.25"), share(MealSlot.SNACK, "0.10"),
                    share(MealSlot.LUNCH, "0.35"), share(MealSlot.DINNER, "0.30")),
            5, List.of(share(MealSlot.BREAKFAST, "0.25"), share(MealSlot.SNACK, "0.10"),
                    share(MealSlot.LUNCH, "0.30"), share(MealSlot.SNACK, "0.10"), share(MealSlot.DINNER, "0.25")),
            6, List.of(share(MealSlot.BREAKFAST, "0.20"), share(MealSlot.SNACK, "0.10"),
                    share(MealSlot.LUNCH, "0.30"), share(MealSlot.SNACK, "0.10"), share(MealSlot.DINNER, "0.20"),
                    share(MealSlot.SNACK, "0.10")));

    private static final Map<MealSlot, Set<MealCategory>> DEFAULT_SLOT_CATEGORIES = Map.of(
            MealSlot.BREAKFAST, EnumSet.of(MealCategory.BREAKFAST),
            MealSlot.LUNCH, EnumSet.of(MealCategory.SOUP, MealCategory.MAIN, MealCategory.SALAD),
            MealSlot.DINNER, EnumSet.of(MealCategory.MAIN, MealCategory.SALAD),
            MealSlot.SNACK, EnumSet.of(MealCategory.SALAD, MealCategory.SNACK, MealCategory.DESSERT));

    public PlanningProperties {
        Map<Integer, List<SlotShare>> mergedSlots = new HashMap<>(DEFAULT_SLOTS);
        if (slots != null) {
            slots.forEach((meals, shares) -> mergedSlots.put(meals, List.copyOf(shares)));
        }
        for (int meals = 1; meals <= MAX_MEALS_PER_DAY; meals++) {
            validateShares(meals, mergedSlots.get(meals));
        }
        slots = Map.copyOf(mergedSlots);

        Map<MealSlot, Set<MealCategory>> mergedCategories = new EnumMap<>(DEFAULT_SLOT_CATEGORIES);
        if (slotCategories != null) {
            slotCategories.forEach((slot, categories) -> mergedCategories.put(slot, Set.copyOf(categories)));
        }
        mergedCategories.forEach((slot, categories) -> {
            if (categories.isEmpty() || !MealCategory.STANDALONE.containsAll(categories)) {
                throw new IllegalArgumentException("smartmeal.planning.slot-categories." + slot + " must contain only standalone meals");
            }
        });
        slotCategories = Map.copyOf(mergedCategories);

        if (candidatesPerDay < 1 || variantsPerDay < 1 || maxSharedRecipes < 0 || repeatIntervalDays < 0
                || alternativesLimit < 1) {
            throw new IllegalArgumentException("smartmeal.planning: counts must be positive");
        }
    }

    public List<SlotShare> slotsFor(int mealsPerDay) {
        List<SlotShare> shares = slots.get(mealsPerDay);
        if (shares == null) {
            throw new IllegalArgumentException("No slot distribution for " + mealsPerDay + " meals per day");
        }
        return shares;
    }

    private static void validateShares(int meals, List<SlotShare> shares) {
        String key = "smartmeal.planning.slots[" + meals + "]";
        if (shares == null || shares.size() != meals) {
            throw new IllegalArgumentException(key + " must list " + meals + " meals");
        }
        BigDecimal sum = BigDecimal.ZERO;
        for (SlotShare share : shares) {
            if (share.slot() == null || share.share() == null || share.share().signum() <= 0) {
                throw new IllegalArgumentException(key + ": slot and a positive share are required");
            }
            sum = sum.add(share.share());
        }
        if (sum.subtract(BigDecimal.ONE).abs().compareTo(SHARE_EPSILON) > 0) {
            throw new IllegalArgumentException(key + ": shares add up to " + sum + ", expected 1");
        }
    }

    private static SlotShare share(MealSlot slot, String share) {
        return new SlotShare(slot, new BigDecimal(share));
    }

    /** One meal of the day and its share of the daily kcal. */
    public record SlotShare(MealSlot slot, BigDecimal share) {
    }

    /**
     * @param kcal     relative deviation of the day kcal (0.10 = ±10%)
     * @param macros   relative deviation of protein, fat, carbs of the day
     * @param slotKcal relative deviation of a meal from its slot's kcal after portion fitting;
     *                 recipes outside it are not considered for the slot
     */
    public record Tolerance(
            @DefaultValue("0.10") double kcal,
            @DefaultValue("0.15") double macros,
            @DefaultValue("0.25") double slotKcal
    ) {
    }

    /** Portion multiplier range and step (0.75, 1.0, 1.25, 1.5 by default). */
    public record Portion(
            @DefaultValue("0.75") BigDecimal min,
            @DefaultValue("1.5") BigDecimal max,
            @DefaultValue("0.25") BigDecimal step
    ) {

        public Portion {
            if (min.signum() <= 0 || step.signum() <= 0 || max.compareTo(min) < 0) {
                throw new IllegalArgumentException("smartmeal.planning.portion: 0 < min <= max, step > 0");
            }
        }
    }

    /**
     * Day score: {@code kcal·|Δkcal|/kcal + protein·|Δp|/p + fat·|Δf|/f + carbs·|Δc|/c
     * + budget·max(0, cost − budget)/budget + repeat·repeats} (relative deviations, lower is better).
     */
    public record Weights(
            @DefaultValue("4") double kcal,
            @DefaultValue("2") double protein,
            @DefaultValue("1") double fat,
            @DefaultValue("1") double carbs,
            @DefaultValue("3") double budget,
            @DefaultValue("2") double repeat
    ) {
    }
}
