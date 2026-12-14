package org.smart.meal.pricing.domain;

/** State of a store synchronization run ({@code scrape_run}). */
public enum RunStatus {
    RUNNING,
    SUCCESS,
    /** the scraper or the sync failed with an error; nothing was changed */
    FAILED,
    /** the sanity check failed (empty scrape or too many products disappeared); nothing was changed */
    ABORTED
}
