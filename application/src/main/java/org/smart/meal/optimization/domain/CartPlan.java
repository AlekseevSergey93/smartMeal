package org.smart.meal.optimization.domain;

import org.smart.meal.shopping.PurchaseItem;

import java.util.List;

/**
 * Result of the optimization.
 *
 * @param options best options, cheapest first; empty when nothing can be bought or no set of stores satisfies
 *                the limits (number of stores, minimum order)
 * @param missing positions outside the returned carts, including those omitted due to store limits
 * @param searchLimited the time budget expired before all requested options were proved optimal
 */
public record CartPlan(List<CartOption> options, List<PurchaseItem> missing, boolean searchLimited) {

    public CartPlan {
        options = List.copyOf(options);
        missing = List.copyOf(missing);
    }
}
