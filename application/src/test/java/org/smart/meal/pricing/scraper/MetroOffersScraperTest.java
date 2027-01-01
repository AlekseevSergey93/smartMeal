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

    private final ProductImportFilter filter = new ProductImportFilter(List.of("Pets", "Home & Cleaning"),
            List.of("Baby & Special Diet / Baby Care", "Baby & Special Diet / Baby Food",
                    "Drinks / Beer & Cider", "Drinks / Wine", "Drinks / Spirits & Mixers"), null, null, null);
    private final MetroOffersScraper scraper = new MetroOffersScraper(uri -> fixture(), new ObjectMapper(), filter);

    @Test
    void readsEligibleProductsOfTheEmbeddedList() throws IOException {
        List<ScrapedProduct> products = scraper.scrape();

        assertThat(products).hasSize(7);
        assertThat(products).extracting(ScrapedProduct::externalId)
                .containsExactly("377709", "64719", "343632", "72703", "396082", "63249", "414431");
        assertThat(products).allSatisfy(p -> assertThat(p.url()).isEqualTo(MetroOffersScraper.OFFERS.toString()));
    }

    @Test
    void keepsFoodAndUnknownDepartmentsButSkipsHouseholdAndBabyCare() throws IOException {
        var products = scraper.parse("""
                <script>window.METRO_OFFERS = [
                {"t":"Dishwasher Salt","n":"1","ge":"Home & Cleaning","c":"DISHWASHING"},
                {"t":"Wet wipes","n":"1","ge":"Baby & Special Diet","c":"BABY CARE"},
                {"t":"Milk","n":"1","ge":"Baby & Special Diet","c":"BABY FOOD"},
                {"t":"Vegan cheese","n":"1","ge":"Baby & Special Diet","c":"VEGAN"},
                {"t":"Warsteiner Beer Non Alcoholic Bottle","n":"1","ge":"Drinks","c":"BEER & CIDER"},
                {"t":"Schweppes Pink Grapefruit 6x330ml","n":"1","ge":"Drinks","c":"SPIRITS & MIXERS"},
                {"t":"Beer 0.0% 6x330ml","n":"1","ge":"Drinks","c":"BEER & CIDER"},
                {"t":"Wine 10.0%","n":"1","ge":"Drinks","c":"WINE"},
                {"t":"Vodka","n":"1","ge":"Drinks","c":"SPIRITS & MIXERS"},
                {"t":"Strepsils Honey & Lemon","n":"1","ge":"Confectionery","c":"Mints & Candy"},
                {"t":"Lurpak Unsalted Foil","n":"1","ge":"Dairy, Cheese & Deli"},
                {"t":"Sponge Fingers","n":"1","ge":"Pantry"},
                {"t":"Unknown","n":"1"}];</script>
                """);
        assertThat(products).extracting(ScrapedProduct::name)
                .containsExactly("Vegan cheese", "Warsteiner Beer Non Alcoholic Bottle",
                        "Schweppes Pink Grapefruit 6x330ml", "Beer 0.0% 6x330ml",
                        "Lurpak Unsalted Foil", "Sponge Fingers", "Unknown");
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
        var soda = scraper.parse("""
                <script>window.METRO_OFFERS = [{"t":"Soda Tins 330ml X8","n":"1","ge":"Drinks","c":"SODA"}];</script>
                """);
        assertThat(soda.getFirst().pack()).isEqualTo(Pack.of("2640", PackUnit.ML));
        assertThat(byId().get("63249").pack()).isEqualTo(Pack.of("6", PackUnit.PCS));
    }

    @Test
    void pageWithoutTheEmbeddedListIsAnError() {
        MetroOffersScraper broken = new MetroOffersScraper(uri -> "<html><body>maintenance</body></html>",
                new ObjectMapper(), filter);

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
