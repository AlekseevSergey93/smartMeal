package org.smart.meal.pricing.scraper;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.smart.meal.pricing.domain.FailureKind;
import org.smart.meal.pricing.domain.Pack;
import org.smart.meal.pricing.domain.PackParser;
import org.smart.meal.pricing.domain.PackUnit;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class WoltScraper implements StoreScraper {

    @FunctionalInterface
    interface Client {
        String get(URI uri, Instant deadline, AttemptStats stats) throws IOException;
    }

    private static final Logger log = LoggerFactory.getLogger(WoltScraper.class);
    private static final String API = "https://consumer-api.wolt.com/consumer-api/consumer-assortment/v1/venues/slug/";
    private final String code;
    private final String venue;
    private final URI home;
    private final Client http;
    private final ObjectMapper json;
    private final ProductImportFilter filter;

    WoltScraper(String code, String venue, Client http, ObjectMapper json, ProductImportFilter filter) {
        this.code = code;
        this.venue = venue;
        this.home = URI.create("https://wolt.com/en/cyp/limassol/venue/" + venue);
        this.http = http;
        this.json = json;
        this.filter = filter;
    }

    @Override
    public String storeCode() {
        return code;
    }

    @Override
    public List<ScrapedProduct> scrape() throws IOException {
        return catalogue().products();
    }

    @Override
    public Catalogue catalogue() throws IOException {
        return catalogue(Instant.MAX);
    }

    @Override
    public Catalogue catalogue(Instant deadline) throws IOException {
        return catalogue(deadline, new AttemptStats());
    }

    @Override
    public Catalogue catalogue(Instant deadline, AttemptStats stats) throws IOException {
        try {
            return download(deadline, stats);
        } catch (JsonProcessingException e) {
            throw new ScraperException(FailureKind.PARSE, "Malformed Wolt JSON for " + venue);
        } catch (DateTimeException | IllegalArgumentException e) {
            throw new ScraperException(FailureKind.VALIDATION, "Invalid Wolt product data for " + venue);
        }
    }

    private Catalogue download(Instant deadline, AttemptStats stats) throws IOException {
        String html = http.get(home, deadline, stats);
        stats.stage(AttemptStats.Stage.PARSE);
        Element state = Jsoup.parse(html).selectFirst("script.query-state[type=application/json]");
        if (state == null) {
            throw new ScraperException(FailureKind.PARSE, "Missing Wolt query state for " + venue);
        }
        JsonNode queries = array(json.readTree(state.data()), "queries");
        JsonNode details = query(queries, "venue", "static");
        if (!"EUR".equals(details.path("venue").path("currency").asText())) {
            throw new ScraperException(FailureKind.VALIDATION, "Unknown Wolt currency for " + venue);
        }
        BigDecimal minimum = cents(details, "order_minimum");
        Map<String, Category> categories = new LinkedHashMap<>();
        collectCategories(array(query(queries, "venue-assortment", "category-listing"), "categories"), "", categories);
        if (categories.isEmpty()) {
            throw new ScraperException(FailureKind.VALIDATION, "Empty Wolt category tree for " + venue);
        }
        Map<String, ScrapedProduct> products = new LinkedHashMap<>();
        stats.categories((int) categories.values().stream()
                .filter(c -> c.leaf() && !filter.excluded(code, c.name())).count());
        int skippedCategories = 0;
        int skippedCards = 0;
        // Keep even excluded nodes in the index: collections can reference their IDs.
        for (Category category : categories.values()) {
            if (!category.leaf() || filter.excluded(code, category.name())) {
                skippedCategories++;
                continue;
            }
            skippedCards += readCategory(category, categories, products, deadline, stats);
            stats.completedCategory();
        }
        log.info("Store {}: skipped {} categories and {} excluded or unassigned cards",
                code, skippedCategories, skippedCards);
        return new Catalogue(List.copyOf(products.values()), minimum, temporarilyClosed(queries));
    }

    // Some venues expose availability in the dynamic query, separately from the order minimum.
    private boolean temporarilyClosed(JsonNode queries) {
        for (JsonNode query : queries) {
            JsonNode key = query.path("queryKey");
            if ("venue".equals(key.path(0).asText()) && venue.equals(key.path(2).asText())) {
                JsonNode data = query.path("state").path("data");
                if (closed(data) || closed(data.path("venue"))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean closed(JsonNode venue) {
        return !venue.path("online").asBoolean(true) || !venue.path("is_open").asBoolean(true)
                || venue.path("temporarily_closed").asBoolean() || venue.path("is_temporarily_closed").asBoolean();
    }

    private JsonNode query(JsonNode queries, String group, String type) throws IOException {
        for (JsonNode query : queries) {
            JsonNode key = query.path("queryKey");
            if (group.equals(key.path(0).asText()) && type.equals(key.path(1).asText())
                    && venue.equals(key.path(2).asText())) {
                return query.path("state").path("data");
            }
        }
        throw new ScraperException(FailureKind.PARSE, "Missing " + type + " for " + venue);
    }

    private record Category(String slug, String name, boolean leaf) {}

    private static void collectCategories(JsonNode nodes, String parent, Map<String, Category> categories)
            throws IOException {
        for (JsonNode node : nodes) {
            String name = parent + text(node, "name");
            String slug = text(node, "slug");
            JsonNode children = array(node, "subcategories");
            categories.putIfAbsent(text(node, "id"), new Category(slug, name, children.isEmpty()));
            collectCategories(children, name + " / ", categories);
        }
    }

    private int readCategory(Category category, Map<String, Category> categories,
                             Map<String, ScrapedProduct> products, Instant deadline,
                             AttemptStats stats) throws IOException {
        String slug = category.slug();
        Set<String> tokens = new HashSet<>();
        String token = null;
        int pageNumber = 1;
        int skipped = 0;
        do {
            UriComponentsBuilder url = UriComponentsBuilder.fromUriString(API + venue)
                    .pathSegment("assortment", "categories", "slug", "{slug}").queryParam("language", "en");
            URI uri = token == null ? url.encode().buildAndExpand(slug).toUri()
                    : url.queryParam("page_token", "{token}").encode().buildAndExpand(slug, token).toUri();
            String body = http.get(uri, deadline, stats);
            stats.stage(AttemptStats.Stage.PARSE);
            JsonNode page = json.readTree(body);
            stats.stage(AttemptStats.Stage.PAGINATION);
            JsonNode metadata = page.path("metadata");
            if (!slug.equals(page.path("category").path("slug").asText())
                    || !metadata.path("page").isIntegralNumber() || metadata.get("page").asLong() != pageNumber
                    || !metadata.has("next_page_token")) {
                throw new ScraperException(FailureKind.VALIDATION,
                        "Unexpected Wolt category response for " + slug + " page " + pageNumber);
            }
            skipped += readItems(page, category, categories, products, stats);
            stats.stage(AttemptStats.Stage.PAGINATION);
            token = metadata.get("next_page_token").isNull() ? null : text(metadata, "next_page_token");
            if (token != null && !tokens.add(token)) {
                throw new ScraperException(FailureKind.VALIDATION, "Repeated page token for " + slug);
            }
            pageNumber++;
        } while (token != null);
        return skipped;
    }

    private int readItems(JsonNode page, Category category, Map<String, Category> categories,
                           Map<String, ScrapedProduct> products, AttemptStats stats) throws IOException {
        stats.stage(AttemptStats.Stage.VALIDATION);
        // Collections such as Fasting Favourites group cards by the underlying grocery department.
        Map<String, Category> expected = new HashMap<>();
        for (JsonNode group : array(page, "categories")) {
            Category department = categories.getOrDefault(text(group, "id"), category);
            for (JsonNode id : array(group, "item_ids")) {
                if (!id.isTextual() || id.asText().isBlank()) {
                    throw new ScraperException(FailureKind.VALIDATION, "Invalid Wolt item ID in " + category.slug());
                }
                expected.merge(id.asText(), department, (first, next) -> admissible(first, null) ? first : next);
            }
        }
        int skipped = 0;
        Set<String> missing = new HashSet<>(expected.keySet());
        JsonNode items = array(page, "items");
        stats.page(expected.size(), items.size());
        for (JsonNode item : items) {
            String id = text(item, "id");
            missing.remove(id);
            Category department = expected.getOrDefault(id, category);
            // An unassigned collection card may still be admitted by its own department later.
            if (!admissible(department, item.path("name").textValue())) {
                stats.getSample().record(id, item, "FILTERED");
                skipped++;
                stats.products(products.size(), 1, 0);
            } else if (!products.containsKey(id)) {
                stats.getSample().record(id, item, "SELECTED");
                products.put(id, product(item, id, department.name()));
                stats.products(products.size(), 0, 0);
            } else {
                stats.getSample().record(id, item, "DUPLICATE");
                stats.products(products.size(), 0, 1);
            }
        }
        if (!missing.isEmpty()) {
            stats.stage(AttemptStats.Stage.COMPLETENESS);
            stats.missing(missing.size());
            throw new ScraperException(FailureKind.VALIDATION,
                    "Missing " + missing.size() + " Wolt cards in " + category.slug());
        }
        return skipped;
    }

    private boolean admissible(Category department, String name) {
        return !filter.excluded(code, department.name(), name) && !filter.collection(department.name());
    }

    private ScrapedProduct product(JsonNode item, String id, String category) throws IOException {
        String name = text(item, "name");
        BigDecimal now = cents(item, "price");
        BigDecimal was = item.hasNonNull("original_price") ? cents(item, "original_price") : null;
        Pack pack;
        if (item.hasNonNull("sell_by_weight_config")) {
            JsonNode weight = item.get("sell_by_weight_config");
            BigDecimal grams = positive(weight, "grams_per_step");
            pack = new Pack(grams, PackUnit.G);
            now = stepPrice(cents(weight, "price_per_kg"), grams);
            if (was != null) {
                was = stepPrice(was, grams);
            }
        } else {
            pack = PackParser.parse(item.path("unit_info").asText("")).or(() -> PackParser.parse(name)).orElse(null);
        }
        boolean promo = was != null && was.compareTo(now) > 0;
        if (!item.has("disabled_info") || !item.path("is_wolt_plus_only").isBoolean()
                || (item.hasNonNull("purchasable_balance") && !item.get("purchasable_balance").isNumber())) {
            throw new ScraperException(FailureKind.VALIDATION, "Missing Wolt availability fields for " + id);
        }
        boolean available = !item.hasNonNull("disabled_info") && !item.get("is_wolt_plus_only").booleanValue()
                && (!item.hasNonNull("purchasable_balance") || item.get("purchasable_balance").asDouble() > 0);
        String url = UriComponentsBuilder.fromUri(home).pathSegment("item-itemid-{id}").encode().buildAndExpand(id)
                .toUriString();
        return new ScrapedProduct(id, name, null, category, url, pack, promo ? was : now, promo ? now : null,
                null, promo ? promoUntil(item) : null, available);
    }

    private static LocalDate promoUntil(JsonNode item) {
        String end = item.path("item_price_discount_validity_period").path("end_date").asText(null);
        if (end == null) {
            return null;
        }
        if (end.length() == 10) {
            return LocalDate.parse(end);
        }
        return OffsetDateTime.parse(end).atZoneSameInstant(ZoneId.of("Asia/Nicosia")).toLocalDate();
    }

    private static BigDecimal stepPrice(BigDecimal perKg, BigDecimal grams) {
        return perKg.multiply(grams).movePointLeft(3).setScale(2, RoundingMode.HALF_UP);
    }

    private static JsonNode array(JsonNode node, String field) throws IOException {
        if (node == null || !node.path(field).isArray()) {
            throw new ScraperException(FailureKind.VALIDATION, "Missing Wolt array " + field);
        }
        return node.get(field);
    }

    private static String text(JsonNode node, String field) throws IOException {
        if (!node.path(field).isTextual() || node.get(field).asText().isBlank()) {
            throw new ScraperException(FailureKind.VALIDATION, "Missing Wolt field " + field);
        }
        return node.get(field).asText();
    }

    private static BigDecimal cents(JsonNode node, String field) throws IOException {
        if (!node.path(field).isIntegralNumber() || node.get(field).decimalValue().signum() < 0) {
            throw new ScraperException(FailureKind.VALIDATION, "Invalid Wolt amount " + field);
        }
        return node.get(field).decimalValue().movePointLeft(2);
    }

    private static BigDecimal positive(JsonNode node, String field) throws IOException {
        if (!node.path(field).isNumber() || node.get(field).decimalValue().signum() <= 0) {
            throw new ScraperException(FailureKind.VALIDATION, "Invalid Wolt quantity " + field);
        }
        return node.get(field).decimalValue();
    }
}
