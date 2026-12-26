package org.smart.meal.catalog;

/**
 * Lifecycle of an imported recipe.
 * <ul>
 *     <li>{@link #IMPORTED} - parsed, but data is incomplete (unmatched ingredients, unknown weight,
 *     missing nutrients or category);</li>
 *     <li>{@link #NEEDS_REVIEW} - missing USDA coverage after a kcal discrepancy, suspect amount or composition;</li>
 *     <li>{@link #ACTIVE} - complete and consistent, eligible for planning only in a standalone category;</li>
 *     <li>{@link #HIDDEN} - hidden manually, never changed automatically.</li>
 * </ul>
 */
public enum RecipeStatus {
    IMPORTED,
    NEEDS_REVIEW,
    ACTIVE,
    HIDDEN
}
