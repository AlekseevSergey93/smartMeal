package org.smart.meal.pricing.matching;

import org.smart.meal.pricing.MatchStatus;

import java.util.UUID;

/**
 * Outcome of automatic matching of a product.
 *
 * @param ingredientId matched or suggested ingredient, {@code null} when nothing was found
 * @param confidence   0..1
 * @param status       {@code AUTO} or {@code PENDING}
 */
public record MatchDecision(UUID ingredientId, double confidence, MatchStatus status) {
}
