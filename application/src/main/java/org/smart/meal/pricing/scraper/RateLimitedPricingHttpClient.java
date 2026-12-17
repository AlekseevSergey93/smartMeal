package org.smart.meal.pricing.scraper;

import org.smart.meal.pricing.domain.FailureKind;
import org.smart.meal.pricing.sync.PricingProperties;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * {@link PricingHttpClient} on the JDK HTTP client with a minimal interval between requests to one host.
 * Requests to one host are serialized.
 */
@Component
class RateLimitedPricingHttpClient implements PricingHttpClient {

    private final HttpClient client;
    private final PricingProperties.Http properties;
    private final Map<String, Long> lastRequestByHost = new ConcurrentHashMap<>();
    private final Map<String, Object> locks = new ConcurrentHashMap<>();

    RateLimitedPricingHttpClient(PricingProperties properties) {
        this.properties = properties.http();
        // Use HTTP/1.1 to avoid reusing HTTP/2 connections closed by the server between requests.
        this.client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(this.properties.timeout())
                .build();
    }

    @Override
    public String get(URI uri) throws IOException {
        return get(uri, new AttemptStats());
    }

    @Override
    public String get(URI uri, AttemptStats stats) throws IOException {
        String host = uri.getHost();
        synchronized (locks.computeIfAbsent(host, h -> new Object())) {
            waitForSlot(host, stats);
            HttpRequest.Builder request = HttpRequest.newBuilder(uri)
                    .timeout(properties.timeout())
                    .header("User-Agent", properties.userAgent())
                    .header("Accept", "application/json, text/html;q=0.9, */*;q=0.8")
                    .GET();
            try (var exchange = stats.request()) {
                var response = client.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
                exchange.response(response.statusCode(), response.body().length);
                if (response.statusCode() < 200 || response.statusCode() >= 300) {
                    throw new ScraperException(response.statusCode() >= 500 ? FailureKind.SERVER : FailureKind.HTTP,
                            "HTTP " + response.statusCode());
                }
                return new String(response.body(), StandardCharsets.UTF_8);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted while fetching " + uri, e);
            } finally {
                lastRequestByHost.put(host, System.currentTimeMillis());
            }
        }
    }

    private void waitForSlot(String host, AttemptStats stats) throws IOException {
        long waitMs = lastRequestByHost.getOrDefault(host, 0L) + properties.requestInterval().toMillis()
                - System.currentTimeMillis();
        if (waitMs > 0) {
            try {
                Thread.sleep(waitMs);
                stats.delay(Duration.ofMillis(waitMs));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted while waiting for rate limit", e);
            }
        }
    }
}
