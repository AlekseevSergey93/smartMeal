/**
 * Pricing module: stores, store products and their prices, promotions, scheduled synchronization of store
 * catalogues (snapshot → sanity check → set-based diff → price history), translation of product names,
 * matching of products with canonical ingredients and the derived meal costs and recipe availability.
 * <p>
 * The base package is the module's public API (event, cost query, moderation service, DTOs); sub-packages
 * are internal.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Pricing")
package org.smart.meal.pricing;
