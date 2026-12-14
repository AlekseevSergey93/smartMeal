package org.smart.meal.catalog.importer;

import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * {@link HttpFetcher} on the JDK HTTP client with a per-host minimal interval between requests
 * (NFR-05). Requests to one host are serialized.
 */
@Component
class RateLimitedHttpFetcher implements HttpFetcher {

    private final HttpClient client;
    private final CatalogImportProperties properties;
    private final Map<String, Long> lastRequestByHost = new ConcurrentHashMap<>();
    private final Map<String, Object> locks = new ConcurrentHashMap<>();

    RateLimitedHttpFetcher(CatalogImportProperties properties) {
        this.properties = properties;
        this.client = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(properties.timeout())
                .build();
    }

    @Override
    public Response fetch(URI uri) throws IOException {
        String host = uri.getHost();
        synchronized (lockFor(host)) {
            waitForSlot(host);
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(properties.timeout())
                    .header("User-Agent", properties.userAgent())
                    .GET()
                    .build();
            try {
                HttpResponse<byte[]> response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
                return new Response(response.statusCode(), response.body(),
                        response.headers().firstValue("Content-Type").orElse(null));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted while fetching " + uri, e);
            } finally {
                lastRequestByHost.put(host, System.currentTimeMillis());
            }
        }
    }

    private Object lockFor(String host) {
        return locks.computeIfAbsent(host, h -> new Object());
    }

    private void waitForSlot(String host) throws IOException {
        long last = lastRequestByHost.getOrDefault(host, 0L);
        long waitMs = last + properties.requestInterval().toMillis() - System.currentTimeMillis();
        if (waitMs > 0) {
            try {
                Thread.sleep(waitMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted while waiting for rate limit", e);
            }
        }
    }
}
