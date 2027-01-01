/**
 * Optimization module: where to buy the shopping list — sets of stores (at most the user's {@code max_stores})
 * and the products and packs to buy in each, minimizing goods + delivery or visit penalty (ADR-6,
 * docs/domain/shopping.md). Options are calculated on request from the current prices and the positions
 * included in the list. Only explicit product choices are persisted.
 * <p>
 * The base package is the module's public API (service, DTOs); sub-packages are internal.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Optimization")
package org.smart.meal.optimization;
