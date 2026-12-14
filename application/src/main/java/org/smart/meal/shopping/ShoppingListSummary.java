package org.smart.meal.shopping;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

/** Shopping list without its positions (list of the user's shopping lists). */
public record ShoppingListSummary(
        UUID id,
        UUID mealPlanId,
        LocalDate startDate,
        int days,
        OffsetDateTime createdAt
) {
}
