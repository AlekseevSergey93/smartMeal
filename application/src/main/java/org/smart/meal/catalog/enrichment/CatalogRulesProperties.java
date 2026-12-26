package org.smart.meal.catalog.enrichment;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.math.BigDecimal;

/**
 * Thresholds of the computed recipe data.
 *
 * @param maxKcalDeviation   relative difference between calculated and source kcal above which a
 *                           complete USDA recalculation is required (0.25 = 25%)
 * @param ketoMaxCarbsG      KETO: carbs per portion, g
 * @param highProteinMinShare HIGH_PROTEIN: min share of kcal from protein
 * @param lowCarbMaxShare    LOW_CARB: max share of kcal from carbs
 * @param quickMaxMinutes    QUICK: max total time
 */
@ConfigurationProperties(prefix = "smartmeal.catalog.rules")
public record CatalogRulesProperties(
        @DefaultValue("0.25") BigDecimal maxKcalDeviation,
        @DefaultValue("10") BigDecimal ketoMaxCarbsG,
        @DefaultValue("0.25") BigDecimal highProteinMinShare,
        @DefaultValue("0.20") BigDecimal lowCarbMaxShare,
        @DefaultValue("30") int quickMaxMinutes
) {
}
