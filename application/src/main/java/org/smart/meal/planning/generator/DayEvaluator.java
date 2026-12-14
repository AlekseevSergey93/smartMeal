package org.smart.meal.planning.generator;

import org.smart.meal.planning.infrastructure.PlanningProperties;

/** Score of a day (lower is better) and the tolerance check, see {@link PlanningProperties.Weights}. */
public class DayEvaluator {

    /** Lower bound of a target in the relative deviation, so a near-zero target does not explode it. */
    private static final double MIN_MACRO_TARGET = 1.0;

    private final PlanningProperties.Weights weights;
    private final PlanningProperties.Tolerance tolerance;

    public DayEvaluator(PlanningProperties.Weights weights, PlanningProperties.Tolerance tolerance) {
        this.weights = weights;
        this.tolerance = tolerance;
    }

    public double score(Macros totals, Macros target, Double cost, Double budget, int repeats) {
        double score = weights.kcal() * deviation(totals.kcal(), target.kcal())
                + weights.protein() * deviation(totals.protein(), target.protein())
                + weights.fat() * deviation(totals.fat(), target.fat())
                + weights.carbs() * deviation(totals.carbs(), target.carbs())
                + weights.repeat() * repeats;
        if (cost != null && budget != null && budget > 0) {
            score += weights.budget() * Math.max(0, cost - budget) / budget;
        }
        return score;
    }

    public boolean withinTolerance(Macros totals, Macros target) {
        return deviation(totals.kcal(), target.kcal()) <= tolerance.kcal()
                && deviation(totals.protein(), target.protein()) <= tolerance.macros()
                && deviation(totals.fat(), target.fat()) <= tolerance.macros()
                && deviation(totals.carbs(), target.carbs()) <= tolerance.macros();
    }

    /** Relative deviation of a meal from its slot kcal. */
    public boolean slotKcalFits(double kcal, double targetKcal) {
        return deviation(kcal, targetKcal) <= tolerance.slotKcal();
    }

    static double deviation(double actual, double target) {
        return Math.abs(actual - target) / Math.max(target, MIN_MACRO_TARGET);
    }
}
