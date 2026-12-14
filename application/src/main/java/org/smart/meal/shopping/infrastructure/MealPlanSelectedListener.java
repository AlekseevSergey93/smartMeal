package org.smart.meal.shopping.infrastructure;

import org.smart.meal.planning.MealPlanSelected;
import org.smart.meal.shopping.ShoppingListService;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Policy "when a plan is confirmed — build the shopping list". Runs asynchronously after the confirming
 * transaction commits, in its own transaction; the publication in {@code event_publication} is completed
 * only when the list is saved, otherwise it is resubmitted on restart (ADR-9). Delivery is at-least-once,
 * {@link ShoppingListService#build} is idempotent.
 */
@Component
class MealPlanSelectedListener {

    private final ShoppingListService shoppingLists;

    MealPlanSelectedListener(ShoppingListService shoppingLists) {
        this.shoppingLists = shoppingLists;
    }

    @ApplicationModuleListener
    void on(MealPlanSelected event) {
        shoppingLists.build(event);
    }
}
