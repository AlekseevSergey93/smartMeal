package org.smart.meal.optimization;

import java.util.List;
import java.util.UUID;

/**
 * @param options distinct store-limit winners, highest coverage first
 * @param comparison separate options for the single-store subset if the main options vary in composition
 * @param missing items outside the first option, or all requested items if no order is feasible
 * @param searchLimited true when the search timed out and better options may exist
 */
public record CartOptionsResponse(UUID shoppingListId, int maxStores, List<CartOptionResponse> options,
                                  List<CartOptionResponse> comparison, List<MissingItemResponse> missing,
                                  boolean searchLimited, List<Selection> selections) {

    /** Remain visible even if the chosen store no longer meets its minimum order. */
    public record Selection(UUID shoppingItemId, String itemName, UUID productId, boolean available) {}
}
