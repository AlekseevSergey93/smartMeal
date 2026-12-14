package org.smart.meal.pricing;

import jakarta.validation.constraints.NotNull;

/**
 * Manual decision on a product match.
 *
 * @param status         {@code CONFIRMED} or {@code REJECTED}
 * @param ingredientCode ingredient of a {@code CONFIRMED} match; when absent the suggested one is confirmed
 */
public record MatchDecisionRequest(@NotNull MatchStatus status, String ingredientCode) {
}
