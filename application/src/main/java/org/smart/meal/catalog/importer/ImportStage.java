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
    /** Fetch missing ingredient nutrients from FDC and recalculate recipes. */
    NUTRIENTS,
    /** Recalculate nutrition, tags, allergens and status of all recipes. */
    RECALCULATE,
    /** Link duplicate recipes. */
    DEDUP,
    /** Translate recipes into the other supported locales. */
    TRANSLATE,
    /** Download missing recipe covers (step photos are opt-in). */
    IMAGES
}
