package org.smart.meal.identity;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import org.smart.meal.nutrition.ActivityLevel;
import org.smart.meal.nutrition.Goal;
import org.smart.meal.nutrition.Sex;

import java.math.BigDecimal;
import java.time.LocalDate;

public record ProfileRequest(
        @NotNull Sex sex,
        @NotNull @Past LocalDate birthDate,
        @NotNull @DecimalMin("100") @DecimalMax("250") @Digits(integer = 3, fraction = 1) BigDecimal heightCm,
        @NotNull @DecimalMin("30") @DecimalMax("300") @Digits(integer = 3, fraction = 1) BigDecimal weightKg,
        @NotNull ActivityLevel activityLevel,
        @NotNull Goal goal
) {}
