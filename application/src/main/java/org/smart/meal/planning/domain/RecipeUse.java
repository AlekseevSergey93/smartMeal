package org.smart.meal.planning.domain;

import java.time.LocalDate;
import java.util.UUID;

/** A recipe planned on a date (selected variant of a confirmed plan). */
public record RecipeUse(UUID recipeId, LocalDate startDate, int dayNo) {

    public LocalDate date() {
        return startDate.plusDays(dayNo - 1L);
    }
}
