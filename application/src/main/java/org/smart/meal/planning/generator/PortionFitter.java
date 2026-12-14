package org.smart.meal.planning.generator;

import org.smart.meal.planning.infrastructure.PlanningProperties;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Chooses the portion multiplier: the allowed step closest to {@code target / portion kcal}. */
public class PortionFitter {

    private final double min;
    private final double max;
    private final double step;

    public PortionFitter(PlanningProperties.Portion portion) {
        this.min = portion.min().doubleValue();
        this.max = portion.max().doubleValue();
        this.step = portion.step().doubleValue();
    }

    public double fit(double portionKcal, double targetKcal) {
        if (portionKcal <= 0) {
            return min;
        }
        return clamp(Math.round(targetKcal / portionKcal / step) * step);
    }

    /** Next allowed multiplier in the direction ({@code +1} / {@code -1}), or the same one at the bound. */
    public double next(double multiplier, int direction) {
        return clamp(multiplier + direction * step);
    }

    public boolean allowed(BigDecimal multiplier) {
        double value = multiplier.doubleValue();
        return value >= min - 1e-9 && value <= max + 1e-9;
    }

    public static BigDecimal toDecimal(double multiplier) {
        return BigDecimal.valueOf(multiplier).setScale(2, RoundingMode.HALF_UP);
    }

    private double clamp(double value) {
        double clamped = Math.max(min, Math.min(max, value));
        // avoid 0.7500000001 after repeated additions
        return Math.round(clamped * 100) / 100.0;
    }
}
