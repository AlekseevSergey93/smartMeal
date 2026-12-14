package org.smart.meal.identity;

import java.math.BigDecimal;

/** @param manual set by the user: not recalculated when the profile changes */
public record DailyTargetResponse(
        int kcal,
        BigDecimal protein,
        BigDecimal fat,
        BigDecimal carbs,
        boolean manual
) {}
