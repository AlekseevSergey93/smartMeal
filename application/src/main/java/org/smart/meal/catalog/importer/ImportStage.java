package org.smart.meal.catalog.importer;

/** Stages of the recipe import pipeline; each stage is idempotent and can be re-run. */
public enum ImportStage {
    /** Read sitemaps and download new recipe pages into raw_recipe. */
    CRAWL,
    /** Resume download and parse until maxPages new recipes have been saved per source. */
    PILOT,
    /** Turn downloaded raw recipes into recipes. */
    PARSE,
    /** Re-parse all raw recipes (e.g. after extending the ingredient dictionary). */
    REPARSE,
    /**
     * Match ingredient lines of all downloaded raw recipes without changing the catalog and write the
     * two CSV reports: unmatched names (candidates for new ingredients and aliases) and matched lines whose
     * weight cannot be derived, grouped by ingredient and unit.
     */
    MATCHING_REPORT,
    /** Fetch missing ingredient nutrients from FDC and recalculate recipes. */
    NUTRIENTS,
    /** Recalculate nutrition, tags, allergens and status of all recipes. */
    RECALCULATE,
    /** Link duplicate recipes. */
    DEDUP,
    /** Translate recipes into the other supported locales. */
    TRANSLATE,
    /** Convert local covers and download missing ones as WebP (step photos are opt-in). */
    IMAGES
}
