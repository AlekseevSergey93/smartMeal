package org.smart.meal.optimization;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** Stores are named only for usable packs. Their minimum orders still apply. */
public record MissingItemResponse(UUID shoppingItemId, String name, BigDecimal grams, String reason,
                                  List<String> stores) {
}
