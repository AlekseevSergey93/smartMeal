package org.smart.meal.optimization;

import java.util.List;
import java.util.UUID;

/**
 * Where to buy the shopping list.
 *
 * @param options cheapest first: at most 3, always with the best single-store option when one store sells
 *                everything; empty when nothing can be bought or no set of stores satisfies the limits
 * @param missing positions outside the returned carts, including those omitted due to store limits
 * @param searchLimited true when the search timed out and better options may exist
 */
public record CartOptionsResponse(UUID shoppingListId, int maxStores, List<CartOptionResponse> options,
                                  List<MissingItemResponse> missing, boolean searchLimited) {
}
