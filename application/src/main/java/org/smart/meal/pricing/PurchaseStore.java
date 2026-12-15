package org.smart.meal.pricing;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * A store where products can be bought (enabled, not a reference price source) with its terms of purchase.
 *
 * @param online           orders are delivered ({@code delivery_fee}, {@code free_delivery_from}, {@code min_order}
 *                         apply); otherwise it is visited in person and costs the user's visit penalty
 * @param deliveryFee      delivery cost of an online order, {@code null} when free or unknown
 * @param freeDeliveryFrom order total from which delivery is free, {@code null} when there is no such threshold
 * @param minOrder         smallest allowed order total, {@code null} when there is no minimum
 */
public record PurchaseStore(
        UUID id,
        String code,
        String name,
        boolean online,
        BigDecimal deliveryFee,
        BigDecimal freeDeliveryFrom,
        BigDecimal minOrder
) {
}
