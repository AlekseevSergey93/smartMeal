package org.smart.meal.planning.generator;

import org.smart.meal.catalog.MealCategory;
import org.smart.meal.planning.MealSlot;

import java.util.Set;

/**
 * Meal position of the day.
 *
 * @param mealNo     1-based position in the day
 * @param kcalShare  share of the daily kcal
 * @param categories meal categories that can fill the slot
 */
public record MealSpec(int mealNo, MealSlot slot, double kcalShare, Set<MealCategory> categories) {

    public MealSpec {
        categories = Set.copyOf(categories);
    }

    /** Target of this meal: the daily target scaled by the kcal share (macros keep the day's ratio). */
    public Macros target(Macros daily) {
        return daily.scale(kcalShare);
    }
}
