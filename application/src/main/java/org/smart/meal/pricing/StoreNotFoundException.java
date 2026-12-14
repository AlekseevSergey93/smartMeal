package org.smart.meal.pricing;

public class StoreNotFoundException extends RuntimeException {

    public StoreNotFoundException(String storeCode) {
        super("No store with a scraper: " + storeCode);
    }
}
