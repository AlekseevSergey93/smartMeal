package org.smart.meal.planning;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.smart.meal.catalog.Cuisine;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;

/**
 * Parameters of the menu generation. Omitted values are taken from the user's profile.
 *
 * @param days        1, 3 or 7
 * @param startDate   first day of the plan; default today
 * @param mealsPerDay default from the preferences
 * @param target      daily target; default the user's daily target (required if the user has none)
 * @param budgetEur   budget for the whole period; a soft goal of the score, applied to meals with a known price
 * @param cuisines    default from the preferences; empty = any cuisine
 */
public record GenerateMealPlanRequest(
        @NotNull Integer days,
        LocalDate startDate,
        @Min(1) @Max(6) Integer mealsPerDay,
        @Valid TargetRequest target,
        @DecimalMin("0.01") @DecimalMax("100000") @Digits(integer = 8, fraction = 2) BigDecimal budgetEur,
        Set<Cuisine> cuisines
) {
}
