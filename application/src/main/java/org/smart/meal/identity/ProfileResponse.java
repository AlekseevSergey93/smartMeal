package org.smart.meal.identity;

import org.smart.meal.nutrition.ActivityLevel;
import org.smart.meal.nutrition.Goal;
import org.smart.meal.nutrition.Sex;

import java.math.BigDecimal;
import java.time.LocalDate;

public record ProfileResponse(
        Sex sex,
        LocalDate birthDate,
        int ageYears,
        BigDecimal heightCm,
        BigDecimal weightKg,
        ActivityLevel activityLevel,
        Goal goal
) {}
