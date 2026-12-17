package org.smart.meal.catalog.importer;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.parser.Parser;
import org.smart.meal.catalog.RecipeSource;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.zip.GZIPInputStream;

/** Reads page URLs from a sitemap or sitemap index (plain or gzip-compressed XML). */
@Component
public class SitemapReader {

    private final SourceHttpClient fetcher;

    public SitemapReader(SourceHttpClient fetcher) {
        this.fetcher = fetcher;
    }

    public List<String> readUrls(RecipeSource source, URI sitemap, Predicate<String> sitemapFilter,
                                 Predicate<String> urlFilter) throws IOException {
        Set<String> urls = new LinkedHashSet<>();
        Document document = load(source, sitemap);
        if (!document.select("sitemapindex").isEmpty()) {
            for (Element loc : document.select("sitemapindex > sitemap > loc")) {
                String nested = loc.text().trim();
                if (sitemapFilter.test(nested)) {
                    collect(load(source, URI.create(nested)), urlFilter, urls);
                }
            }
        } else {
            collect(document, urlFilter, urls);
        }
        return new ArrayList<>(urls);
    }

    private static void collect(Document urlset, Predicate<String> urlFilter, Set<String> urls) {
        for (Element loc : urlset.select("urlset > url > loc")) {
            String url = loc.text().trim();
            if (urlFilter.test(url)) {
                urls.add(url);
            }
        }
    }

    private Document load(RecipeSource source, URI uri) throws IOException {
        HttpFetcher.Response response = fetcher.fetch(source, uri);
        if (!response.ok()) {
            throw new IOException("Sitemap " + uri + " returned HTTP " + response.status());
        }
        return Jsoup.parse(decode(response.body()), uri.toString(), Parser.xmlParser());
    }

    private static String decode(byte[] body) throws IOException {
        boolean gzip = body.length > 2 && (body[0] & 0xFF) == 0x1F && (body[1] & 0xFF) == 0x8B;
        if (!gzip) {
            return new String(body, StandardCharsets.UTF_8);
        }
        try (InputStream in = new GZIPInputStream(new ByteArrayInputStream(body))) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
