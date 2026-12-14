package org.smart.meal.pricing.scraper;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.smart.meal.pricing.domain.Pack;
import org.smart.meal.pricing.domain.PackUnit;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Fixture: first page (size 5) of https://www.e-kalathi.gov.cy/ekalathi-website-server/api/fetch-product-list. */
class EKalathiScraperTest {

    private final ObjectMapper json = new ObjectMapper();

    @Test
    void parsesAPageOfTheProductList() throws IOException {
        EKalathiScraper.Page page = new EKalathiScraper(uri -> "", json).parsePage(fixture());

        assertThat(page.last()).isFalse();
        assertThat(page.products()).extracting(ScrapedProduct::externalId)
                .containsExactly("10002074", "10001906", "10000026", "10002031", "10001886");
        ScrapedProduct water = page.products().get(0);
        assertThat(water.name()).isEqualTo("Kykkos 500ml");
        assertThat(water.pack()).isEqualTo(Pack.of("500", PackUnit.ML));
        assertThat(water.regularPrice()).isEqualByComparingTo("0.25");
        assertThat(water.promoPrice()).isNull();
        assertThat(water.brand()).isNull();
        assertThat(water.category()).isEqualTo("WATER");
    }

    @Test
    void readsPagesUntilTheLastOne() throws IOException {
        List<URI> requested = new ArrayList<>();
        EKalathiScraper scraper = new EKalathiScraper(uri -> {
            requested.add(uri);
            return uri.getQuery().contains("page=0")
                    ? page(false, product(1, "Barilla Penne 500g", 1.15))
                    : page(true, product(2, "TRIUMPH FARINA 00 1kg", 0.99));
        }, json);

        List<ScrapedProduct> products = scraper.scrape();

        assertThat(products).extracting(ScrapedProduct::name).containsExactly("Barilla Penne 500g", "TRIUMPH FARINA 00 1kg");
        assertThat(requested).containsExactly(EKalathiScraper.pageUri(0), EKalathiScraper.pageUri(1));
    }

    @Test
    void endlessPagingIsAnError() {
        EKalathiScraper scraper = new EKalathiScraper(uri -> page(false, product(1, "Kykkos 500ml", 0.25)), json);

        assertThatThrownBy(scraper::scrape).isInstanceOf(IOException.class).hasMessageContaining("pages");
    }

    @Test
    void productWithoutPriceIsSkipped() throws IOException {
        String body = """
                {"content": [{"productMasterId": 7, "code": "10000007", "name": "Lays Salted 90g", "startPrice": null},
                             %s], "last": true}
                """.formatted(product(8, "Lays Salted 42g", 0.65));

        assertThat(new EKalathiScraper(uri -> body, json).scrape()).extracting(ScrapedProduct::externalId)
                .containsExactly("10000008");
    }

    private static String page(boolean last, String product) {
        return "{\"content\": [" + product + "], \"last\": " + last + "}";
    }

    private static String product(int id, String name, double price) {
        return """
                {"productMasterId": %d, "code": "1000000%d", "name": "%s", "startPrice": %s}
                """.formatted(id, id, name, price);
    }

    private static String fixture() throws IOException {
        try (InputStream in = EKalathiScraperTest.class.getResourceAsStream("/fixtures/ekalathi/product-list-page0.json")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
