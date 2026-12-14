package org.smart.meal.identity;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

/** Manual daily target: kcal and macronutrients in grams. */
public record DailyTargetRequest(
        @Min(500) @Max(10000) int kcal,
        @NotNull @DecimalMin("0") @DecimalMax("1000") @Digits(integer = 4, fraction = 1) BigDecimal protein,
        @NotNull @DecimalMin("0") @DecimalMax("1000") @Digits(integer = 4, fraction = 1) BigDecimal fat,
        @NotNull @DecimalMin("0") @DecimalMax("2000") @Digits(integer = 4, fraction = 1) BigDecimal carbs
) {}
