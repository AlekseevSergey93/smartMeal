package org.smart.meal.optimization;

import java.util.UUID;

/** A position to buy that no store sells. */
public record MissingItemResponse(UUID shoppingItemId, String name) {
}
