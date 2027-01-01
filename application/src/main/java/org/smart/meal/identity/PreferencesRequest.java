package org.smart.meal.identity;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.smart.meal.catalog.Cuisine;

import java.math.BigDecimal;
import java.util.Set;

/**
 * @param cuisines         preferred cuisines, empty = any
 * @param maxStores        max number of stores in one purchase
 * @param visitPenaltyEur  cost of visiting one more offline store, EUR
 */
public record PreferencesRequest(
        @NotNull Set<@NotNull Cuisine> cuisines,
        @Min(1) @Max(6) int mealsPerDay,
        @Min(1) @Max(UserPlanningProfile.STORE_LIMIT) int maxStores,
        @NotNull @DecimalMin("0") @DecimalMax("100") @Digits(integer = 3, fraction = 2) BigDecimal visitPenaltyEur,
        WineTier wineTier
) {}
