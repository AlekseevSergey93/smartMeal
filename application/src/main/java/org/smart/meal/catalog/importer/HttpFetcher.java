package org.smart.meal.catalog.importer;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;

/** Downloads resources from external sites (rate limited by the implementation). */
public interface HttpFetcher {

    Response fetch(URI uri) throws IOException;

    record Response(int status, byte[] body, String contentType) {

        public boolean ok() {
            return status >= 200 && status < 300;
        }

        public String bodyAsString() {
            return new String(body, StandardCharsets.UTF_8);
        }
    }
}
