package org.smart.meal.planning.generator;

/**
 * Cost of a day split into the priced part and its kcal, so the budget applies to the meals with a known price
 * only (a meal without a price neither costs nothing nor switches the budget off for the whole day).
 *
 * @param known     cost of the meals with a known price, EUR
 * @param knownKcal kcal of those meals
 * @param complete  every meal of the day has a known price
 */
public record DayCost(double known, double knownKcal, boolean complete) {

    /** Cost of a day without meals. */
    public static final DayCost EMPTY = new DayCost(0, 0, true);

    /**
     * Adds {@code multiplier} portions of a meal; a negative multiplier removes portions (portion tuning).
     *
     * @param portionCost cost of one portion, {@code null} if unknown
     */
    public DayCost plus(Double portionCost, double portionKcal, double multiplier) {
        if (portionCost == null) {
            return new DayCost(known, knownKcal, false);
        }
        return new DayCost(known + portionCost * multiplier, knownKcal + portionKcal * multiplier, complete);
    }

    /** Cost of the whole day, {@code null} if the price of any meal is unknown. */
    public Double total() {
        return complete ? known : null;
    }
}
