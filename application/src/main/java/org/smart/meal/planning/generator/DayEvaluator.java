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

    /**
     * @param cost   {@code null} = the cost is not considered
     * @param budget budget of the day in EUR, {@code null} = no budget
     */
    public double score(Macros totals, Macros target, DayCost cost, Double budget, int repeats) {
        double score = weights.kcal() * deviation(totals.kcal(), target.kcal())
                + weights.protein() * deviation(totals.protein(), target.protein())
                + weights.fat() * deviation(totals.fat(), target.fat())
                + weights.carbs() * deviation(totals.carbs(), target.carbs())
                + weights.repeat() * repeats;
        if (cost != null && budget != null && budget > 0) {
            score += weights.budget() * budgetOverrun(cost, totals.kcal(), budget);
        }
        return score;
    }

    /**
     * Relative overrun of the budget by the priced meals. Meals without a price are left out: the priced ones are
     * compared with the share of the day budget equal to their share of the day kcal.
     */
    static double budgetOverrun(DayCost cost, double dayKcal, double budget) {
        double share;
        if (cost.complete()) {
            share = 1;
        } else if (cost.knownKcal() > 0 && dayKcal > 0) {
            share = Math.min(1, cost.knownKcal() / dayKcal);
        } else {
            return 0;
        }
        double knownBudget = budget * share;
        return Math.max(0, cost.known() - knownBudget) / knownBudget;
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
