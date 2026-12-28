package org.smart.meal.optimization.domain;

import org.smart.meal.shopping.PurchaseItem;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Distinct winners for increasing store limits, best coverage first. When composition varies,
 * comparison reprices the single-store basket separately. Missing refers to the first option
 * (or the whole list if even a single order is infeasible).
 */
public record CartPlan(List<CartOption> options, List<CartOption> comparison, List<PurchaseItem> missing,
                       Map<UUID, Availability> availability, boolean searchLimited) {

    public CartPlan {
        availability = Map.copyOf(availability);
    }

    /** What we know about an item if it is omitted from a particular option. */
    public record Availability(Reason reason, List<String> stores) {
        public enum Reason { UNMATCHED, NO_OFFER, UNKNOWN_PACK, MINIMUM_ORDER, OTHER_STORES }
    }
}
