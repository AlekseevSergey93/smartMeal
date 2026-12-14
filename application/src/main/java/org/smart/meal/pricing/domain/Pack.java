package org.smart.meal.pricing.domain;

import java.math.BigDecimal;
import java.util.Objects;

/** Amount of goods in one product pack, e.g. 500 G, 2640 ML (8 × 330 ml), 6 PCS. */
public record Pack(BigDecimal qty, PackUnit unit) {

    public Pack {
        Objects.requireNonNull(qty, "qty");
        Objects.requireNonNull(unit, "unit");
        if (qty.signum() <= 0) {
            throw new IllegalArgumentException("Pack quantity must be positive: " + qty);
        }
        // 500, 500.0 and 500.000 (NUMERIC(12,3) from the database) are the same pack
        qty = qty.stripTrailingZeros();
        if (qty.scale() < 0) {
            qty = qty.setScale(0);
        }
    }

    public static Pack of(String qty, PackUnit unit) {
        return new Pack(new BigDecimal(qty), unit);
    }
}
