package org.smart.meal.shopping;

import jakarta.validation.constraints.NotNull;

/** Includes the position in the purchase or excludes it. */
public record UpdateShoppingItemRequest(@NotNull Boolean include) {
}
