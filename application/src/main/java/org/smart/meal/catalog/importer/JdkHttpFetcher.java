package org.smart.meal.catalog.importer;

import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Locale;
import java.util.Set;

@Component
class JdkHttpFetcher implements HttpFetcher {
    // All URLs, including references in JSON-LD and redirect targets, come from external documents.
    private static final Set<String> DOMAINS = Set.of("eda.ru", "eda.rambler.ru", "img02.rl0.ru",
            "allrecipes.com", "media-allrecipes.com", "imagesvc.meredithcorp.io");

    private final HttpClient client;
    private final CatalogImportProperties properties;

    JdkHttpFetcher(CatalogImportProperties properties) {
        this.properties = properties;
        client = HttpClient.newBuilder().connectTimeout(properties.timeout()).build();
    }

    @Override
    public Response fetch(URI uri) throws IOException {
        String host = uri.getHost() == null ? null : uri.getHost().toLowerCase(Locale.ROOT);
        if (!"https".equals(uri.getScheme()) || host == null || uri.getRawUserInfo() != null
                || (uri.getPort() != -1 && uri.getPort() != 443)
                || DOMAINS.stream().noneMatch(d -> host.equals(d) || host.endsWith("." + d))) {
            throw new IOException("Unexpected catalog resource host: " + host);
        }
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(properties.timeout())
                .header("User-Agent", properties.userAgent())
                .GET()
                .build();
        try {
            HttpResponse<byte[]> response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
            return new Response(response.statusCode(), response.body(),
                    response.headers().firstValue("Content-Type").orElse(null),
                    response.headers().firstValue("Retry-After").orElse(null),
                    response.headers().firstValue("Location").orElse(null));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while fetching " + uri, e);
        }
    }
}
