package org.smart.meal.optimization.domain;

import org.smart.meal.shopping.PurchaseItem;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Savings are defined only for the same shopping item IDs as the best feasible single store. */
public record CartOption(List<StoreCart> stores, BigDecimal goods, BigDecimal storeCosts, BigDecimal total,
                         BigDecimal savings) {

    public CartOption {
        stores = List.copyOf(stores);
    }

    public boolean singleStore() {
        return stores.size() == 1;
    }

    Set<UUID> itemIds() {
        return stores.stream().flatMap(store -> store.lines().stream())
                .map(line -> line.item().itemId()).collect(Collectors.toSet());
    }

    public List<PurchaseItem> missingFrom(List<PurchaseItem> items) {
        Set<UUID> included = itemIds();
        return items.stream().filter(item -> !included.contains(item.itemId())).toList();
    }

    static CartOption of(List<StoreCart> stores) {
        BigDecimal goods = stores.stream().map(StoreCart::goods).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal costs = stores.stream().map(StoreCart::storeCost).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new CartOption(stores, goods, costs, goods.add(costs), null);
    }
}
