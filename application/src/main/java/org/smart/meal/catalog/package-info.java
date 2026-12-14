/**
 * Catalog module: recipes, canonical ingredients, steps, reference data, recipe import
 * (crawling, JSON-LD parsing, ingredient matching, nutrition, deduplication, translation, photos).
 * <p>
 * The base package is the module's public API (query service, DTOs, reference enums);
 * sub-packages are internal.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Catalog")
package org.smart.meal.catalog;
