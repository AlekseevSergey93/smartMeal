package org.smart.meal.shopping;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Shopping list of a confirmed meal plan.
 *
 * @param items   positions to buy, by store section (ingredient category) and name
 * @param staples staples to check at home (not included by default), in the same order
 */
public record ShoppingListResponse(
        UUID id,
        UUID mealPlanId,
        LocalDate startDate,
        int days,
        OffsetDateTime createdAt,
        List<ShoppingItemResponse> items,
        List<ShoppingItemResponse> staples
) {
}
