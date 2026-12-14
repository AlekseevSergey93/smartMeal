package org.smart.meal.planning;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

public record MealPlanSummary(
        UUID id,
        MealPlanStatus status,
        LocalDate startDate,
        int days,
        int mealsPerDay,
        OffsetDateTime createdAt,
        OffsetDateTime confirmedAt
) {
}
