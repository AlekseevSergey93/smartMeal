package org.smart.meal.pricing.scraper;

import org.smart.meal.pricing.sync.PricingProperties;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** One exchange, including the entire body. Redirects must not issue unmetered requests. */
@Component
class WoltTransport {

    static final Duration TIMEOUT = Duration.ofSeconds(60);
    private final HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(TIMEOUT).build();
    private final String userAgent;

    WoltTransport(PricingProperties properties) {
        userAgent = properties.http().userAgent();
    }

    Response fetch(URI uri, Duration timeout) throws IOException, InterruptedException {
        long stop = System.nanoTime() + timeout.toNanos();
        // The assortment API can omit item cards if the client version is absent.
        HttpRequest request = HttpRequest.newBuilder(uri).timeout(timeout)
                .header("User-Agent", userAgent)
                .header("Accept", "application/json, text/html;q=0.9, */*;q=0.8")
                .header("Platform", "Web").header("App-Language", "en")
                .header("Client-Version", "1.16.167").header("ClientVersionNumber", "1.16.167")
                .build();
        if (stop - System.nanoTime() <= 0) {
            throw new HttpTimeoutException("Wolt request time elapsed");
        }
        var future = client.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray());
        try {
            var response = future.get(stop - System.nanoTime(), TimeUnit.NANOSECONDS);
            return new Response(response.statusCode(), response.headers().firstValue("Retry-After").orElse(null),
                    new String(response.body(), StandardCharsets.UTF_8), response.body().length);
        } catch (TimeoutException e) {
            future.cancel(true);
            throw new HttpTimeoutException("Wolt request timed out");
        } catch (InterruptedException e) {
            future.cancel(true);
            throw e;
        } catch (ExecutionException e) {
            throw new IOException("Wolt transport failed", e.getCause());
        }
    }

    record Response(int status, String retryAfter, String body, int bytes) {
        Response(int status, String retryAfter, String body) {
            this(status, retryAfter, body, body.getBytes(StandardCharsets.UTF_8).length);
        }
    }
}
