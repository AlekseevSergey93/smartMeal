package org.smart.meal.pricing.scraper;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ProductImportFilterTest {

    private static final String WOLT = "SKLAVENITIS_WOLT_YPSONAS";
    private static ProductImportFilter configured;
    private final ProductImportFilter filter = new ProductImportFilter(List.of("Pets", "Home & Cleaning"),
            List.of("Baby & Special Diet / Baby Care"), List.of("Baby", "Laundry,Cleaning & Paper"),
            List.of("New", "Drinks"), List.of("Pantry"));

    @BeforeAll
    static void loadConfiguredFilter() throws IOException {
        var sources = new YamlPropertySourceLoader().load("config", new ClassPathResource("application.yml"));
        configured = new Binder(ConfigurationPropertySources.from(sources))
                .bind("smartmeal.pricing.product-filter", ProductImportFilter.class).get();
    }

    @Test
    void comparesWholeSegmentsAndNormalizesSpacingAndCase() {
        assertThat(filter.excluded("ANY", "  home  & CLEANING / Dishwashing / Salt ")).isTrue();
        assertThat(filter.excluded("ANY", "Pets")).isTrue();
        assertThat(filter.excluded("ANY", "Pets Corner")).isFalse();
        assertThat(filter.excluded("ANY", "Pantry / Pets")).isFalse();
        assertThat(filter.excluded(WOLT, "Laundry, Cleaning & Paper")).isTrue();
        assertThat(filter.excluded(WOLT, "Baby/Wet Wipes")).isTrue();
        assertThat(filter.excluded(WOLT, "Baby / Children's Milk")).isTrue();
        assertThat(filter.excluded("METRO", "Baby / Wet Wipes")).isFalse();
        assertThat(filter.excluded("METRO", "Baby & Special Diet / BABY CARE")).isTrue();
        assertThat(filter.collection("Drinks")).isTrue();
        assertThat(filter.collection("Drinks / Juices")).isFalse();
    }

    @Test
    void opensOnlyWineLeavesAndContinuesToProtectNonFoodAndZeroAlcohol() {
        assertThat(configured.excluded(WOLT, "Drinks / Wines & Champagnes")).isTrue();
        assertThat(configured.excluded(WOLT, "Drinks / Wines & Champagnes / White Wines")).isFalse();
        assertThat(configured.excluded(WOLT, "Alcohol / Wines / Red Wines")).isFalse();
        assertThat(configured.excluded(WOLT, "CAVA / ROSE WINES")).isTrue();
        assertThat(configured.excluded(WOLT, "Wine, Champagne / Prosecco, Sparkling Wines")).isTrue();
        assertThat(configured.excluded(WOLT, "Wine, Champagne / Alcohol Free Wines")).isFalse();
        assertThat(configured.excluded(WOLT, "Pets / White Wines")).isTrue();
        assertThat(configured.excluded("METRO", "Pets / White Wines", "Dry White Wine 750ml")).isTrue();
        assertThat(configured.excluded("METRO", "Drinks / Wine", "Dry White Wine 750ml")).isFalse();
        assertThat(configured.excluded("METRO", "Drinks / Wine", "Red Semi Dry 12%")).isTrue();
        assertThat(configured.excluded("METRO", "Drinks / Wine", "White Wine 0%")).isFalse();
    }

    @Test
    void reportsButAllowsUnknownCategories() {
        assertThat(filter.excluded("METRO", null)).isFalse();
        assertThat(filter.known(null)).isFalse();
        assertThat(filter.excluded("METRO", "Future")).isFalse();
        assertThat(filter.known("Future")).isFalse();
        assertThat(filter.known("PANTRY / Salt")).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "TOBACCO PRODUCTS / VAPES\r", "Kiosk / E-cigarettes", "Shisha Accessories",
            "Electronics & Gadgets / Smart Watch", "BATTERIES🔋  / DURACEL🔋",
            "GENTS  GARMENTS", "Socks & Tights", "Kitchenware / Cooking Utensils",
            "HOME & LIVING / DINNERWARE", "Houseware 🍽️ / Cooking And Dining",
            "Health Care / Vitamins", "MOLEQLAR / CAPSULES", "⚕ PHARMACY ⚕ / 💊PAIN KILLERS & TABLETS",
            "Toys 🎁👶👧👦 / DOLLS&BEAUTY SET", "Toys, Funko POP & Anime Figures / Lego",
            "Gardening 🪴 / Garden Soil 🟫", "GARDEN  & FLOWER STORE / BOUQUETS & FLOWERS",
            "Garden & Flower Store/Indoor Plants", "Garden & Flower Store / Trees"
    })
    void skipsWholeNonFoodDepartments(String path) {
        assertThat(configured.excluded("WOLT_MARKET", path)).isTrue();
        assertThat(configured.excluded(WOLT, path + " / Child", "Product")).isTrue();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "Confectionery / Mints & Candy | Strepsils Honey & Lemon 24's | Halls Cherry 32g",
            "Cupboard Food / Sweets | ASPIRIN 20 Tablets 500 mg | Orange candy",
            "Cupboard Food / Food Supplements & Vitamins | SupraVit Active 20 Tablets | Sws Tomato Ketchup",
            "Bio Products / Superfoods & Supplements | Bio Turmeric Capsules | Biofresco Cacao 200gr",
            "⚕ PHARMACY ⚕ / 💪HEALTH & SUPPLEMENTS 🛡 | Lanes Vitamin C 20Tabs | Vitamin Water",
            "BIO, Organic / Bio Fitness | Lions Mane 60 Capsules | Protein pancake mix",
            "Toys, Funko POP & Anime Figures / Various | Funko Pen Topper | Oho Lentil Chips Batman 90g",
            "Toys, Funko POP & Anime Figures / Various | One Piece Shopping Bag | Oho Chips Batman Pizza 50g",
            "Toys & Collectibles / Craft & Activity Kits | Taba Mochi Whale | Leda Apple Popping Candy 1g",
            "International Food / Asian, Mexican | Bamboo Chopsticks | Soy Sauce",
            "Monthly Offers / Home, Office | Tefal Frying Pan 26cm | Tea",
            "Back to School | Power   Bank 10000mAh | Fruit Bar",
            "Beach Stuff | Slippers for Beach | Water",
            "WINTER  SPECIAL (WARM ) | Sun Land Shoes Size 37 | Hot Chocolate",
            "New Arrivals | Nicotine Pouches | Bevelini Cigarillos Cocoa Hazelnut",
            "New Arrivals | Potted Plant | Plant Based Milk"
    })
    void checksIndividualNamesInMixedDepartments(String path, String rejected, String kept) {
        assertThat(configured.excluded(WOLT, path)).isFalse();
        assertThat(configured.excluded(WOLT, path, rejected)).isTrue();
        assertThat(configured.excluded(WOLT, path, kept)).isFalse();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "Fresh Vegetables / Edible Flowers | Edible Flowers",
            "Pantry / Seeds | Sunflower Seeds",
            "Drinks / Sports & Vitamin Drinks | Vitamin C Water",
            "Protein, Supplements / Protein Snacks | Chocolate Protein Bar",
            "Holiday / Beverages | Christmas Santa's Stockings Tea",
            "Coffee | Espresso Capsules",
            "Oils | Sunflower Oil For Frying Pan",
            "Seasonal / Festive Chocolates | Hot Wheels Advent Calendar",
            "Wafers / Wafers | Bevelini Cigarillos Cocoa Hazelnut"
    })
    void preservesGroceries(String path, String name) {
        assertThat(configured.excluded("WOLT_MARKET", path, name)).isFalse();
        assertThat(configured.excluded("METRO", path, name)).isFalse();
    }
}
