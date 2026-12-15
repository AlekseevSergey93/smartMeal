package org.smart.meal.optimization.domain;

import org.smart.meal.pricing.StoreOffer;
import org.smart.meal.shopping.PurchaseItem;

import java.math.BigDecimal;

/** A position of the list bought as {@code packs} packs of one product. */
public record CartLine(PurchaseItem item, StoreOffer offer, int packs, BigDecimal cost) {
}
