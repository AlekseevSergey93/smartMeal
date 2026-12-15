package org.smart.meal.optimization.domain;

import org.smart.meal.shopping.PurchaseItem;

import java.util.List;

/**
 * Result of the optimization.
 *
 * @param options best options, cheapest first; empty when nothing can be bought or no set of stores satisfies
 *                the limits (number of stores, minimum order)
 * @param missing positions sold by no store (or not matched with an ingredient): not in any option
 */
public record CartPlan(List<CartOption> options, List<PurchaseItem> missing) {

    public CartPlan {
        options = List.copyOf(options);
        missing = List.copyOf(missing);
    }
}
