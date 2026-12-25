package org.smart.meal.catalog;

/** Credit for an illustrative photograph sourced separately from the recipe. */
public record PhotoCredit(String title, String page, String author, String license, String licenseUrl,
                          String provider) {}
