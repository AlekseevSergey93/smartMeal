package org.smart.meal.nutrition;

import java.math.BigDecimal;
import java.util.Objects;

/** Input of the daily target calculation. */
public record BodyProfile(
        Sex sex,
        int ageYears,
        BigDecimal heightCm,
        BigDecimal weightKg,
        ActivityLevel activityLevel,
        Goal goal
) {

    public BodyProfile {
        Objects.requireNonNull(sex, "sex");
        Objects.requireNonNull(heightCm, "heightCm");
        Objects.requireNonNull(weightKg, "weightKg");
        Objects.requireNonNull(activityLevel, "activityLevel");
        Objects.requireNonNull(goal, "goal");
        if (ageYears <= 0 || heightCm.signum() <= 0 || weightKg.signum() <= 0) {
            throw new IllegalArgumentException("Age, height and weight must be positive");
        }
    }
}
