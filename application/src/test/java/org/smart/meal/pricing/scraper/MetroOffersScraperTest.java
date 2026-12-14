package org.smart.meal.pricing.scraper;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.smart.meal.pricing.domain.Pack;
import org.smart.meal.pricing.domain.PackUnit;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Fixture: trimmed copy of https://www.metro.com.cy/en/current_offers (2026-12-14). */
class MetroOffersScraperTest {

    private final MetroOffersScraper scraper = new MetroOffersScraper(uri -> fixture(), new ObjectMapper());

    @Test
    void readsAllProductsOfTheEmbeddedList() throws IOException {
        List<ScrapedProduct> products = scraper.scrape();

        assertThat(products).hasSize(8);
        assertThat(products).extracting(ScrapedProduct::externalId)
                .containsExactly("377709", "64719", "343632", "66609", "72703", "396082", "63249", "414431");
        assertThat(products).allSatisfy(p -> assertThat(p.url()).isEqualTo(MetroOffersScraper.OFFERS.toString()));
    }

    @Test
    void discountedProductHasRegularAndPromoPrice() throws IOException {
        ScrapedProduct beetroot = byId().get("377709");

        assertThat(beetroot.name()).isEqualTo("Halvatzis Steamed Beetroot 500g");
        assertThat(beetroot.brand()).isEqualTo("Halvatzis Makedoniki");
        assertThat(beetroot.category()).isEqualTo("Vegetables / FRESH VEGETABLES");
        assertThat(beetroot.pack()).isEqualTo(Pack.of("500", PackUnit.G));
        assertThat(beetroot.regularPrice()).isEqualByComparingTo("2.39");
        assertThat(beetroot.promoPrice()).isEqualByComparingTo("1.89");
        assertThat(beetroot.promoLabel()).isEqualTo("-21%");
        assertThat(beetroot.promoUntil()).isEqualTo(LocalDate.of(2026, 12, 31));
    }

    @Test
    void everydayPriceHasNoPromotion() throws IOException {
        ScrapedProduct kefir = byId().get("414431");

        assertThat(kefir.regularPrice()).isEqualByComparingTo("1.38");
        assertThat(kefir.promoPrice()).isNull();
        assertThat(kefir.promoLabel()).isNull();
        assertThat(kefir.promoUntil()).isNull();
        assertThat(kefir.pack()).isEqualTo(Pack.of("500", PackUnit.ML));
    }

    @Test
    void discountWithoutLabelKeepsThePromoPrice() throws IOException {
        ScrapedProduct milk = byId().get("72703");

        assertThat(milk.regularPrice()).isEqualByComparingTo("0.78");
        assertThat(milk.promoPrice()).isEqualByComparingTo("0.69");
        assertThat(milk.promoLabel()).isNull();
    }

    @Test
    void weighedProductIsPricedPerKilogram() throws IOException {
        // no pack in the name, the unit price "1Kg=€6.25" equals the price: sold by weight
        assertThat(byId().get("343632").pack()).isEqualTo(Pack.of("1000", PackUnit.G));
        // discounted: "1Kg= €9.90 now €7.45"
        ScrapedProduct gammon = byId().get("64719");
        assertThat(gammon.pack()).isEqualTo(Pack.of("1000", PackUnit.G));
        assertThat(gammon.regularPrice()).isEqualByComparingTo(new BigDecimal("9.90"));
    }

    @Test
    void multipacksAndPieces() throws IOException {
        assertThat(byId().get("66609").pack()).isEqualTo(Pack.of("2640", PackUnit.ML));
        assertThat(byId().get("63249").pack()).isEqualTo(Pack.of("6", PackUnit.PCS));
    }

    @Test
    void pageWithoutTheEmbeddedListIsAnError() {
        MetroOffersScraper broken = new MetroOffersScraper(uri -> "<html><body>maintenance</body></html>",
                new ObjectMapper());

        assertThatThrownBy(broken::scrape).isInstanceOf(IOException.class).hasMessageContaining("METRO_OFFERS");
    }

    private Map<String, ScrapedProduct> byId() throws IOException {
        return scraper.scrape().stream().collect(Collectors.toMap(ScrapedProduct::externalId, Function.identity()));
    }

    private static String fixture() throws IOException {
        try (InputStream in = MetroOffersScraperTest.class.getResourceAsStream("/fixtures/metro/current-offers.html")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
