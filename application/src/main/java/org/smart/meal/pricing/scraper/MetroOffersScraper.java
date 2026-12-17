package org.smart.meal.pricing.scraper;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.smart.meal.pricing.domain.Pack;
import org.smart.meal.pricing.domain.PackParser;
import org.smart.meal.pricing.domain.PackUnit;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * METRO Supermarkets (2 stores in Limassol): the offers page embeds the whole list as JSON in
 * {@code window.METRO_OFFERS} ({@code t} name, {@code b} brand, {@code n} current price, {@code w} price
 * before the discount, {@code s} discount label, {@code k} kind, {@code ed} last day, {@code u} unit price,
 * {@code p} photo URL whose file name is the article number, {@code ge} / {@code c} department and section).
 * Items without {@code w} are everyday prices.
 */
@Component
public class MetroOffersScraper implements StoreScraper {

    private static final Logger log = LoggerFactory.getLogger(MetroOffersScraper.class);
    static final String CODE = "METRO";
    static final URI OFFERS = URI.create("https://www.metro.com.cy/en/current_offers");
    private static final Pattern OFFERS_JSON =
            Pattern.compile("window\\.METRO_OFFERS\\s*=\\s*(\\[.*?\\])\\s*;\\s*</script>", Pattern.DOTALL);
    private static final Pattern PHOTO_ID = Pattern.compile("/(\\d+)\\.\\w+(?:\\?|$)");
    private static final Pattern UNIT_PRICE = Pattern.compile(
            "^\\s*1\\s*(kg|l)\\s*=\\s*€\\s*([\\d.,]+)(?:\\s*now\\s*€\\s*([\\d.,]+))?", Pattern.CASE_INSENSITIVE);

    private final PricingHttpClient http;
    private final ObjectMapper json;
    private final ProductImportFilter filter;

    public MetroOffersScraper(PricingHttpClient http, ObjectMapper json, ProductImportFilter filter) {
        this.http = http;
        this.json = json;
        this.filter = filter;
    }

    @Override
    public String storeCode() {
        return CODE;
    }

    @Override
    public List<ScrapedProduct> scrape() throws IOException {
        return parse(http.get(OFFERS));
    }

    @Override
    public Catalogue catalogue(Instant deadline, AttemptStats stats) throws IOException {
        String html = http.get(OFFERS, stats);
        stats.stage(AttemptStats.Stage.PARSE);
        return new Catalogue(parse(html, stats), null, false);
    }

    /** Products of the offers page; fails when the embedded list is missing (the page layout changed). */
    List<ScrapedProduct> parse(String html) throws IOException {
        return parse(html, new AttemptStats());
    }

    private List<ScrapedProduct> parse(String html, AttemptStats stats) throws IOException {
        Matcher offers = OFFERS_JSON.matcher(html);
        if (!offers.find()) {
            throw new IOException("window.METRO_OFFERS not found on " + OFFERS + ": the page layout changed");
        }
        JsonNode items = json.readTree(offers.group(1));
        stats.page(items.size(), items.size());
        List<ScrapedProduct> products = new ArrayList<>(items.size());
        int skipped = 0;
        for (JsonNode item : items) {
            String category = category(item);
            if (filter.excluded(CODE, category, text(item, "t"))) {
                skipped++;
                continue;
            }
            product(item, category).ifPresent(products::add);
        }
        log.info("Store {}: skipped {} excluded offers", CODE, skipped);
        stats.products(products.size(), skipped, 0);
        return products;
    }

    private static Optional<ScrapedProduct> product(JsonNode item, String category) {
        String name = text(item, "t");
        BigDecimal now = price(text(item, "n"));
        if (name == null || now == null) {
            return Optional.empty();
        }
        BigDecimal was = price(text(item, "w"));
        boolean promotion = was != null && now.compareTo(was) < 0;
        BigDecimal regular = promotion ? was : now;
        String label = promotion ? text(item, "s") : null;
        LocalDate until = promotion ? date(text(item, "ed")) : null;
        Pack pack = PackParser.parse(name).orElseGet(() -> soldByWeight(text(item, "u"), now));
        return Optional.of(new ScrapedProduct(externalId(item, name), name, text(item, "b"), category,
                OFFERS.toString(), pack,
                regular, promotion ? now : null, label, until));
    }

    /** Department and section: {@code ge} / {@code c}, e.g. "Home & Cleaning / DISHWASHING". */
    private static String category(JsonNode item) {
        String department = text(item, "ge");
        String section = text(item, "c");
        if (department == null) {
            return section;
        }
        return section == null ? department : department + " / " + section;
    }

    /** Article number from the photo URL ({@code …/leaflet/377709.webp}), otherwise the name. */
    private static String externalId(JsonNode item, String name) {
        String photo = text(item, "p");
        if (photo != null) {
            Matcher id = PHOTO_ID.matcher(photo);
            if (id.find()) {
                return id.group(1);
            }
        }
        return "name:" + name.strip().toLowerCase(Locale.ROOT);
    }

    /**
     * Weighed goods have no pack in the name, their price is per kg / l: the unit price ("1Kg=€6.25",
     * "1Kg= €9.90 now €7.45") equals the current price.
     */
    private static Pack soldByWeight(String unitPrice, BigDecimal now) {
        if (unitPrice == null) {
            return null;
        }
        Matcher unit = UNIT_PRICE.matcher(unitPrice);
        if (!unit.find()) {
            return null;
        }
        BigDecimal current = price(unit.group(3) != null ? unit.group(3) : unit.group(2));
        if (current == null || current.compareTo(now) != 0) {
            return null;
        }
        return unit.group(1).equalsIgnoreCase("kg") ? Pack.of("1000", PackUnit.G) : Pack.of("1000", PackUnit.ML);
    }

    private static String text(JsonNode item, String field) {
        JsonNode value = item.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        String text = value.asText().strip();
        return text.isEmpty() ? null : text;
    }

    private static BigDecimal price(String text) {
        if (text == null) {
            return null;
        }
        try {
            return new BigDecimal(text.replace(',', '.'));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static LocalDate date(String text) {
        if (text == null) {
            return null;
        }
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
