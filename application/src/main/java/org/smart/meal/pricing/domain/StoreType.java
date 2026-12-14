package org.smart.meal.pricing.domain;

/**
 * {@link #REFERENCE} is a market-wide price source (e-kalathi: the lowest price over the chains of Cyprus):
 * used for meal costs and availability, but not a place to buy.
 */
public enum StoreType {
    ONLINE,
    OFFLINE,
    REFERENCE
}
