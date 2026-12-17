package org.smart.meal.pricing.scraper;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Downloads the full eligible catalogue of one store. One implementation per store; the store is identified
 * by {@link #storeCode()} ({@code store.code}). A scraper only reads the source: diffing and saving are done
 * by the synchronization.
 */
public interface StoreScraper {

    String storeCode();

    /**
     * All eligible products currently offered. Must either return the complete catalogue or throw: a partial result
     * would mark the missing products as deleted (the sanity check only limits the damage).
     */
    List<ScrapedProduct> scrape() throws IOException;

    default Catalogue catalogue() throws IOException {
        return new Catalogue(scrape(), null, false);
    }

    /** Automatic imports have a hard stop. Direct stores do not use Wolt windows. */
    default Catalogue catalogue(Instant deadline) throws IOException {
        return catalogue();
    }

    default Catalogue catalogue(Instant deadline, AttemptStats stats) throws IOException {
        return catalogue(deadline);
    }

    /** Minimum in EUR when supplied by the source, otherwise retain the store configuration. */
    record Catalogue(List<ScrapedProduct> products, BigDecimal minimumOrder, boolean temporarilyClosed) {
        public Catalogue {
            products = List.copyOf(products);
        }
    }
}
