package org.smart.meal.optimization.domain;

import java.math.BigDecimal;
import java.util.List;

/**
 * A set of stores and the products bought in each.
 *
 * @param total   goods + store costs
 * @param savings how much cheaper than the best single-store option; {@code null} when no single store sells
 *                everything that can be bought
 */
public record CartOption(List<StoreCart> stores, BigDecimal goods, BigDecimal storeCosts, BigDecimal total,
                         BigDecimal savings) {

    public CartOption {
        stores = List.copyOf(stores);
    }

    public boolean singleStore() {
        return stores.size() == 1;
    }

    static CartOption of(List<StoreCart> stores) {
        BigDecimal goods = stores.stream().map(StoreCart::goods).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal costs = stores.stream().map(StoreCart::storeCost).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new CartOption(stores, goods, costs, goods.add(costs), null);
    }
}
