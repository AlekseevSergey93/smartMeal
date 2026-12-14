package org.smart.meal.pricing.cost;

import org.smart.meal.pricing.domain.Pack;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** A usable product (matched, on sale) of an ingredient with what is needed for its price per gram. */
public record PricedProduct(UUID ingredientId, Pack pack, BigDecimal regularPrice, BigDecimal promoPrice,
                            LocalDate promoUntil) {
}
