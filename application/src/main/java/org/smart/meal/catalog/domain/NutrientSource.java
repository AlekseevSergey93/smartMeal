package org.smart.meal.catalog.domain;

/** Where ingredient nutrients come from. {@link #MANUAL} values are never overwritten by imports. */
public enum NutrientSource {
    FDC,
    MANUAL
}
