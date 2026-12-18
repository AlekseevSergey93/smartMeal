package org.smart.meal.pricing;

/**
 * Result of matching the automatically matched products again (after the ingredient dictionary changed) and of
 * the recalculation that follows it.
 *
 * @param products          automatically matched products considered ({@code AUTO}, {@code PENDING}, non-food excluded)
 * @param changed           products whose ingredient, confidence or status changed
 * @param auto              products now matched automatically
 * @param pending           products now waiting for moderation
 * @param pricedIngredients ingredients with a known price per gram after the recalculation
 * @param recipesScored     recipes whose availability score changed
 * @param recipesCosted     recipes with a known portion cost (Redis cache replaced)
 */
public record ProductRematchResponse(int products, int changed, int auto, int pending, int pricedIngredients,
                                     int recipesScored, int recipesCosted) {
}
