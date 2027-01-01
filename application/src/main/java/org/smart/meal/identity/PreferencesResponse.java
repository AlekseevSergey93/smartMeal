package org.smart.meal.identity;

import org.smart.meal.catalog.Cuisine;

import java.math.BigDecimal;
import java.util.Set;

public record PreferencesResponse(
        Set<Cuisine> cuisines,
        int mealsPerDay,
        int maxStores,
        BigDecimal visitPenaltyEur,
        WineTier wineTier
) {}
