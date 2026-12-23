package org.smart.meal.catalog.importer;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;

/** One HTTP exchange. SourceHttpClient applies pacing and retries. */
public interface HttpFetcher {

    Response fetch(URI uri) throws IOException;

    default Response fetchImage(URI uri) throws IOException {
        return fetch(uri);
    }

    record Response(int status, byte[] body, String contentType, String retryAfter, String location) {
        public Response(int status, byte[] body, String contentType) {
            this(status, body, contentType, null, null);
        }

        public boolean ok() {
            return status >= 200 && status < 300;
        }

        public String bodyAsString() {
            return new String(body, StandardCharsets.UTF_8);
        }
    }
}
