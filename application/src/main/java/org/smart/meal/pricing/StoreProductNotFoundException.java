package org.smart.meal.pricing;

import java.util.UUID;

public class StoreProductNotFoundException extends RuntimeException {

    public StoreProductNotFoundException(UUID id) {
        super("Store product not found: " + id);
    }
}
