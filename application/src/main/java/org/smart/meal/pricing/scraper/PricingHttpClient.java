package org.smart.meal.pricing.scraper;

import java.io.IOException;
import java.net.URI;

/** HTTP GET for scrapers, rate limited per host (NFR-05). Non-2xx responses are errors. */
public interface PricingHttpClient {

    String get(URI uri) throws IOException;

    default String get(URI uri, AttemptStats stats) throws IOException {
        return get(uri);
    }
}
