package org.smart.meal.pricing.scraper;

import java.io.IOException;
import java.util.List;

/**
 * Downloads the full current catalogue of one store. One implementation per store; the store is identified
 * by {@link #storeCode()} ({@code store.code}). A scraper only reads the source: diffing and saving are done
 * by the synchronization.
 */
public interface StoreScraper {

    String storeCode();

    /**
     * All products currently offered. Must either return the complete catalogue or throw: a partial result
     * would mark the missing products as deleted (the sanity check only limits the damage).
     */
    List<ScrapedProduct> scrape() throws IOException;
}
