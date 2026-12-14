package org.smart.meal.pricing.scraper;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.smart.meal.pricing.domain.PackParser;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;

/**
 * e-kalathi.gov.cy — the price observatory of Cyprus. Its public JSON API lists ~500 basic products with the
 * lowest current price over all chains ({@code startPrice}); prices per chain need an account, so the source
 * is a {@code REFERENCE} store. Names are English and contain the pack size.
 * <p>
 * {@code GET /fetch-product-list?page=N&size=M} returns a Spring page: {@code content[]} with
 * {@code productMasterId}, {@code code}, {@code name}, {@code startPrice}; {@code last} ends the paging.
 */
@Component
public class EKalathiScraper implements StoreScraper {

    static final String CODE = "EKALATHI";
    static final String API = "https://www.e-kalathi.gov.cy/ekalathi-website-server/api";
    static final int PAGE_SIZE = 100;
    /** Guard against an endless paging loop if the API stops reporting the last page. */
    static final int MAX_PAGES = 100;

    private final PricingHttpClient http;
    private final ObjectMapper json;

    public EKalathiScraper(PricingHttpClient http, ObjectMapper json) {
        this.http = http;
        this.json = json;
    }

    @Override
    public String storeCode() {
        return CODE;
    }

    @Override
    public List<ScrapedProduct> scrape() throws IOException {
        List<ScrapedProduct> products = new ArrayList<>();
        for (int page = 0; page < MAX_PAGES; page++) {
            Page result = parsePage(http.get(pageUri(page)));
            products.addAll(result.products());
            if (result.last()) {
                return products;
            }
        }
        throw new IOException("e-kalathi product list has more than " + MAX_PAGES + " pages, paging is broken");
    }

    static URI pageUri(int page) {
        return URI.create(API + "/fetch-product-list?page=" + page + "&size=" + PAGE_SIZE);
    }

    /** One page of the product list. */
    Page parsePage(String body) throws IOException {
        JsonNode root = json.readTree(body);
        JsonNode content = root.get("content");
        if (content == null || !content.isArray()) {
            throw new IOException("Unexpected e-kalathi product list: no content");
        }
        List<ScrapedProduct> products = new ArrayList<>(content.size());
        for (JsonNode item : content) {
            JsonNode price = item.get("startPrice");
            String name = item.path("name").asText("").strip();
            String id = item.hasNonNull("code") ? item.get("code").asText() : item.path("productMasterId").asText("");
            if (price == null || !price.isNumber() || name.isEmpty() || id.isBlank()) {
                continue;
            }
            String category = item.hasNonNull("productCategoryNameEnglish")
                    ? item.get("productCategoryNameEnglish").asText() : null;
            products.add(new ScrapedProduct(id, name, null, category, null, PackParser.parse(name).orElse(null),
                    price.decimalValue(), null, null, null));
        }
        return new Page(products, root.path("last").asBoolean(true));
    }

    record Page(List<ScrapedProduct> products, boolean last) {
    }
}
