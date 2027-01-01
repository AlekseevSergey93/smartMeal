package org.smart.meal.pricing.domain;

import org.junit.jupiter.api.Test;
import org.smart.meal.identity.WineTier;
import org.smart.meal.pricing.scraper.ScrapedProduct;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.smart.meal.pricing.domain.WineSelection.*;

class WineSelectionTest {
    private static final String RED = "WINE CELLAR 🍷 / RED WINES";

    @Test
    void priceIsPer750MlAndBoundariesAreInclusive() {
        Pack ml = Pack.of("750", PackUnit.ML);
        assertThat(tier(new BigDecimal("3"), ml)).isEqualTo(WineTier.ECONOMY);
        assertThat(tier(new BigDecimal("5"), ml)).isEqualTo(WineTier.STANDARD);
        assertThat(tier(new BigDecimal("8"), ml)).isEqualTo(WineTier.STANDARD);
        assertThat(tier(new BigDecimal("12"), ml)).isEqualTo(WineTier.PREMIUM);
        assertThat(tier(new BigDecimal("12.01"), ml)).isNull();
        assertThat(tier(new BigDecimal("2.50"), Pack.of("1000", PackUnit.ML))).isNull();
        assertThat(tier(new BigDecimal("1.69"), Pack.of("187", PackUnit.ML))).isEqualTo(WineTier.STANDARD);
        assertThat(tier(new BigDecimal("6"), Pack.of("1", PackUnit.PCS))).isNull();
    }

    @Test
    void requiresAnUnambiguousStillDryWine() {
        assertThat(code(RED, "Merlot Dry 750ml")).isEqualTo("wine_red_dry");
        assertThat(code("Drinks / WINE", "Dry White Wine 12.0%")).isEqualTo("wine_white_dry");
        assertThat(code("Drinks / WINE", "Dry Wine")).isNull();
        assertThat(code("Cava / Local Wine", "Dry Red 75cl")).isEqualTo("wine_red_dry");
        assertThat(code("Cava / Imported Wine", "Dry 75cl")).isNull();
        assertThat(code("Wine Cellar / Wines", "Palomino Dry White Wine")).isEqualTo("wine_white_dry");
        assertThat(code("Beer, Wine & Spirits / Wines & Aperitifs", "Othello Red Dry")).isEqualTo("wine_red_dry");
        assertThat(code("Wine, Champagne / Miniature Bottles", "Dry White 187ml")).isEqualTo("wine_white_dry");
        assertThat(code("Home / Offers", "Red Dry 750ml")).isNull();
        assertThat(code("Organic / Wine, Cider", "Dry Red Cider")).isNull();
        assertThat(code("Pantry", "Red Dry Onions")).isNull();
        for (String label : List.of("Dry White", "Semi-Dry Red", "Medium Dry", "Off Dry", "Dry Rosé",
                "Dry Sparkling", "Dry Red Wine Vinegar", "Red Wine", "Alcohol-Free Dry Red", "Red Dry 0.0%",
                "Red Dry 6x750ml")) {
            assertThat(code(RED, label)).as(label).isNull();
        }
    }

    @Test
    void availabilityPromotionsAndPackConflicts() {
        LocalDate date = LocalDate.of(2027, 1, 1);
        var ml = Pack.of("750", PackUnit.ML);
        var promo = new ScrapedProduct("1", "Red Dry", null, RED, null, ml,
                new BigDecimal("14"), new BigDecimal("8"), null, date);
        var unavailable = new ScrapedProduct("2", "Other Dry", null, RED, null, ml,
                new BigDecimal("7"), null, null, null, false);
        var conflict = new ScrapedProduct("3", "Dry 500ml", null, RED, null, ml,
                new BigDecimal("6"), null, null, null);
        assertThat(select(List.of(unavailable, conflict, promo), date)).containsExactly(promo);
        assertThat(select(List.of(promo), date.plusDays(1))).isEmpty();
    }
}
