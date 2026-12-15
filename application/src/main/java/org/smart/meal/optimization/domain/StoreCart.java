package org.smart.meal.optimization.domain;

import org.smart.meal.pricing.PurchaseStore;

import java.math.BigDecimal;
import java.util.List;

/**
 * What is bought in one store of a cart option.
 *
 * @param storeCost delivery of an online order (0 from the free delivery threshold) or the visit penalty
 */
public record StoreCart(PurchaseStore store, List<CartLine> lines, BigDecimal goods, BigDecimal storeCost) {

    public StoreCart {
        lines = List.copyOf(lines);
    }
}
