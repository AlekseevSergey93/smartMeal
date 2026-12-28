package org.smart.meal.optimization.domain;

import org.smart.meal.pricing.PurchaseStore;

import java.math.BigDecimal;
import java.math.RoundingMode;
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

    boolean meetsMinimum() {
        return !store.online() || store.minOrder() == null || goods.compareTo(store.minOrder()) >= 0;
    }

    static StoreCart of(PurchaseStore store, List<CartLine> lines, BigDecimal visitPenalty) {
        BigDecimal goods = lines.stream().map(CartLine::cost).reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
        boolean free = store.online() && store.freeDeliveryFrom() != null
                && goods.compareTo(store.freeDeliveryFrom()) >= 0;
        BigDecimal fee = free ? BigDecimal.ZERO : fixedCost(store, visitPenalty);
        return new StoreCart(store, lines, goods, fee.setScale(2, RoundingMode.HALF_UP));
    }

    static BigDecimal fixedCost(PurchaseStore store, BigDecimal visitPenalty) {
        if (!store.online()) {
            return visitPenalty;
        }
        return store.feesExcluded() || store.deliveryFee() == null ? BigDecimal.ZERO : store.deliveryFee();
    }
}
