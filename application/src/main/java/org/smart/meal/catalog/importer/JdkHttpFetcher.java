package org.smart.meal.catalog.importer;

import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;

@Component
class JdkHttpFetcher implements HttpFetcher {
    // All URLs, including references in JSON-LD and redirect targets, come from external documents.
    private static final Set<String> DOMAINS = Set.of("eda.ru", "eda.rambler.ru", "img02.rl0.ru");

    private final HttpClient client;
    private final CatalogImportProperties properties;

    JdkHttpFetcher(CatalogImportProperties properties) {
        this.properties = properties;
        client = HttpClient.newBuilder().connectTimeout(properties.timeout()).build();
    }

    @Override
    public Response fetch(URI uri) throws IOException {
        return fetch(uri, HttpResponse.BodyHandlers.ofByteArray());
    }

    @Override
    public Response fetchImage(URI uri) throws IOException {
        if (EdaRuParser.isPlaceholder(uri.getPath())) {
            return new Response(404, new byte[0], null);
        }
        return fetch(uri, boundedBody(WebpCodec.MAX_BYTES));
    }

    private Response fetch(URI uri, HttpResponse.BodyHandler<byte[]> body) throws IOException {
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
            HttpResponse<byte[]> response = client.send(request, body);
            return new Response(response.statusCode(), response.body(),
                    response.headers().firstValue("Content-Type").orElse(null),
                    response.headers().firstValue("Retry-After").orElse(null),
                    response.headers().firstValue("Location").orElse(null));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while fetching " + uri, e);
        }
    }

    /** Bound chunked responses too, without losing HttpRequest's timeout during body transfer. */
    static HttpResponse.BodyHandler<byte[]> boundedBody(int limit) {
        return info -> {
            if (info.statusCode() < 200 || info.statusCode() >= 300) {
                return HttpResponse.BodySubscribers.replacing(new byte[0]);
            }
            return new LimitedBody(limit);
        };
    }

    private static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final HttpResponse.BodySubscriber<byte[]> delegate = HttpResponse.BodySubscribers.ofByteArray();
        private Flow.Subscription subscription;
        private int remaining;

        LimitedBody(int limit) {
            remaining = limit;
        }

        public CompletionStage<byte[]> getBody() { return delegate.getBody(); }
        public void onComplete() { delegate.onComplete(); }
        public void onError(Throwable error) { delegate.onError(error); }

        public void onSubscribe(Flow.Subscription flow) {
            subscription = flow;
            delegate.onSubscribe(flow);
        }

        public void onNext(List<ByteBuffer> buffers) {
            for (ByteBuffer buffer : buffers) {
                if (buffer.remaining() > remaining) {
                    subscription.cancel();
                    delegate.onError(new IOException("Image exceeds byte limit"));
                    return;
                }
                remaining -= buffer.remaining();
            }
            delegate.onNext(buffers);
        }
    }
}
