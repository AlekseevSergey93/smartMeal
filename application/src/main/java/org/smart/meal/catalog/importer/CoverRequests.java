package org.smart.meal.catalog.importer;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Set;

import static org.smart.meal.catalog.importer.CoverVision.JSON;

/** Fixed API endpoints. Even redirects and URLs received from trusted APIs are untrusted. */
class CoverRequests {
    private static final Set<String> APIS = Set.of("commons.wikimedia.org","en.wikipedia.org",
            "ru.wikipedia.org","api.openverse.org");
    private static final String AGENT =
            "SmartMealCoverBot/1.0 (https://smartmeal.io/; https://github.com/AlekseevSergey93/smartMeal)";
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final JdbcTemplate db;
    private long next;

    CoverRequests(JdbcTemplate db) { this.db = db; }

    boolean paused(String provider) {
        return Boolean.TRUE.equals(db.queryForObject("""
                SELECT EXISTS(SELECT FROM catalog_cover_limit WHERE provider=? AND resume_at>now())
                """, Boolean.class, provider));
    }

    void pause(String provider, String reason, long seconds) {
        db.update("""
                INSERT INTO catalog_cover_limit(provider,reason,resume_at) VALUES (?,?,now()+?*interval '1 second')
                ON CONFLICT(provider) DO UPDATE SET reason=excluded.reason,
                    resume_at=greatest(catalog_cover_limit.resume_at,excluded.resume_at)
                """, provider, reason, seconds);
    }

    static boolean imageUrl(String value) {
        try {
            URI uri = URI.create(value);
            return "https".equals(uri.getScheme()) && uri.getPort()==-1 && uri.getRawUserInfo()==null
                    && ("upload.wikimedia.org".equals(uri.getHost()) || "thumb.wikimedia.org".equals(uri.getHost()))
                    && uri.getPath().startsWith("/wikipedia/commons/") && !uri.getPath().contains("..");
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    JsonNode api(String uri) throws IOException {
        var url = URI.create(uri);
        if (!"https".equals(url.getScheme()) || url.getPort()!=-1 || url.getRawUserInfo()!=null
                || !APIS.contains(url.getHost())) throw new IOException("Unexpected API URL");
        var json = JSON.readTree(fetch(url, 2_000_000));
        if (json.has("error")) {
            String code = json.path("error").path("code").asText("unknown");
            if (code.startsWith("cirrussearch-")) {
                pause("cirrus", code, 120);
                return JSON.createObjectNode();
            }
            if (code.equals("maxlag") || code.equals("ratelimited")) pause("wikimedia", code, 90);
            throw new IOException("Wiki API " + code);
        }
        if (!json.isObject() || !json.has("query") && !json.has("batchcomplete")
                && !json.has("results") && !json.has("continue")) {
            throw new IOException("Unexpected search result");
        }
        return json;
    }

    byte[] image(String url, int limit) throws IOException {
        if (!imageUrl(url)) throw new IOException("Unexpected image URL");
        return fetch(URI.create(url), limit);
    }

    private byte[] fetch(URI url, int limit) throws IOException {
        boolean openverse = "api.openverse.org".equals(url.getHost());
        String provider = openverse ? "openverse" : "wikimedia";
        if (paused(provider)) throw new IOException(provider + " cooling down");
        try {
            long wait = next - System.nanoTime();
            if (wait > 0) Thread.sleep(Duration.ofNanos(wait));
            next = System.nanoTime() + Duration.ofMillis(1200).toNanos();
            var request = HttpRequest.newBuilder(url).header("User-Agent", AGENT)
                    .timeout(Duration.ofSeconds(30)).build();
            var response = http.send(request, JdkHttpFetcher.boundedBody(limit));
            int code = response.statusCode();
            if (code==429 || code==503 || code==401 || code==403) {
                long seconds = retryAfter(response.headers().firstValue("Retry-After").orElse(""));
                pause(provider, "HTTP " + code, Math.max(seconds, code==403 || code==401 ? 21600 : 120));
            }
            if (openverse && response.headers().firstValueAsLong("x-ratelimit-available-anon_search")
                    .orElse(0) < 2) pause(provider, "Daily search limit", 86400);
            if (code!=200) throw new IOException(url.getHost() + " HTTP " + code);
            if (imageUrl(url.toString()) && !response.headers().firstValue("Content-Type").orElse("").startsWith("image/")) {
                throw new IOException("Unexpected photo content type");
            }
            return response.body();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IOException("Search interrupted", ex);
        }
    }

    static long retryAfter(String header) {
        try {
            return Long.parseLong(header);
        } catch (NumberFormatException ignored) {
            try {
                return Duration.between(Instant.now(),
                        ZonedDateTime.parse(header, DateTimeFormatter.RFC_1123_DATE_TIME)).toSeconds()+1;
            } catch (DateTimeParseException e) {
                return 120;
            }
        }
    }
}
