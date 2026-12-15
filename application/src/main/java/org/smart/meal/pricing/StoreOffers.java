package org.smart.meal.pricing;

import java.util.List;

/** Purchase stores and their products of the requested ingredients. */
public record StoreOffers(List<PurchaseStore> stores, List<StoreOffer> offers) {

    public StoreOffers {
        stores = List.copyOf(stores);
        offers = List.copyOf(offers);
    }
}
