package org.smart.meal.pricing.matching;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.smart.meal.TestcontainersConfiguration;
import org.smart.meal.i18n.AppLocale;
import org.smart.meal.i18n.MachineTranslator;
import org.smart.meal.pricing.ProductClassifier;
import org.smart.meal.pricing.ProductClassifier.Classification;
import org.smart.meal.pricing.TestStores;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Translation of new product names and matching with the seeded ingredient dictionary (V3). The translation
 * engine and the classifier (LLM, phase 7) are stubs.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class ProductEnrichmentServiceTest {

    @MockitoBean
    private MachineTranslator translator;

    @MockitoBean
    private ProductClassifier classifier;

    @Autowired
    private ProductEnrichmentService enrichment;

    @Autowired
    private JdbcTemplate jdbc;

    private TestStores stores;
    /** Names the classifier was asked about. */
    private final List<String> classified = new ArrayList<>();

    @BeforeEach
    void setUp() {
        stores = new TestStores(jdbc);
        given(classifier.classify(anyList())).willAnswer(call -> {
            List<String> names = call.getArgument(0);
            classified.addAll(names);
            return names.stream()
                    .map(n -> n.startsWith("Feta PDO") ? Optional.of(new Classification("feta", 0.95))
                            : Optional.<Classification>empty())
                    .toList();
        });
    }

    @AfterEach
    void tearDown() {
        stores.deleteTestStores();
    }

    @Test
    void greekNamesAreTranslatedAndMatchedByTheEnglishName() {
        TestStores.Store store = stores.store("el", "OFFLINE", true);
        given(translator.translate(anyList(), eq(AppLocale.EL), eq(AppLocale.EN))).willAnswer(call -> {
            List<String> texts = call.getArgument(0);
            return texts.stream().map(t -> switch (t) {
                case "Φέτα ΠΟΠ 400γρ" -> Optional.of("Feta PDO 400g");
                case "Ντομάτες" -> Optional.of("Tomatoes");
                default -> Optional.<String>empty();
            }).toList();
        });
        UUID feta = stores.product(store, "Φέτα ΠΟΠ 400γρ").insert();
        UUID tomatoes = stores.product(store, "Ντομάτες").insert();
        UUID unknown = stores.product(store, "Χαρτοπετσέτες").insert();

        ProductEnrichmentService.Result result = enrichment.enrich(store.id());

        assertThat(result.translated()).isEqualTo(2);
        assertThat(row(tomatoes)).containsEntry("name_en", "Tomatoes").containsEntry("match_status", "AUTO");
        assertThat(ingredientCode(tomatoes)).isEqualTo("tomato");
        // "Feta PDO": the dictionary covers half of the name, the classifier is sure
        assertThat(row(feta)).containsEntry("name_en", "Feta PDO 400g").containsEntry("match_status", "AUTO");
        assertThat(ingredientCode(feta)).isEqualTo("feta");
        assertThat((BigDecimal) row(feta).get("match_confidence")).isEqualByComparingTo("0.95");
        // not translated: Greek name, no Greek aliases → moderation without a suggestion
        assertThat(row(unknown)).containsEntry("name_en", null).containsEntry("match_status", "PENDING")
                .containsEntry("ingredient_id", null);
        assertThat(result.auto()).isEqualTo(2);
        assertThat(result.pending()).isEqualTo(1);
    }

    @Test
    void englishNamesAreCopiedWithoutTheTranslationEngine() {
        TestStores.Store store = stores.store();
        UUID rice = stores.product(store, "Rice 1kg").insert();

        enrichment.enrich(store.id());

        assertThat(row(rice)).containsEntry("name_en", "Rice 1kg").containsEntry("match_status", "AUTO");
        assertThat((BigDecimal) row(rice).get("match_confidence")).isEqualByComparingTo("1");
        assertThat(ingredientCode(rice)).isEqualTo("rice");
        verify(translator, never()).translate(anyList(), eq(AppLocale.EL), eq(AppLocale.EN));
        assertThat(classified).as("sure rule match needs no classifier").isEmpty();
    }

    @Test
    void rematchesReviewedShelfNamesWithoutPromotingSimilarProductsOrOverridingModeration() {
        TestStores.Store store = stores.store();
        UUID wheat = stores.product(store, "Dari Celini Wheat Grits 800g")
                .category("FOODS OF THE WORLD / Eastern Europe").match("whey", "PENDING", "0.125").insert();
        UUID grass = stores.product(store, "Fresh Lemongrass 100g")
                .category("ASIAN CUISINE / ASIAN VEGETABLES").match("lemongrass", "PENDING", "0.5").insert();
        UUID paste = stores.product(store, "Patak's Curry Paste Mild 283gr")
                .category("SAUCES, OILS & DIPS / SAUCES").match("curry_paste", "PENDING", "0.5").insert();
        UUID milk = stores.product(store, "MILKMAID Sweetened Condensed Milk 397g")
                .category("Food Cupboard / Milk & Creamers").insert();
        UUID seeds = stores.product(store, "Amalia Raw Pumpkin Seeds 200g").category("NUTS / Raw Nuts").insert();
        UUID rejected = stores.product(store, "Alion Fresh Lemongrass, 100 g")
                .category("Vegetables / Herbs").match(null, "REJECTED", null).insert();
        UUID tea = stores.product(store, "Fresh Lemongrass Tea 100g").category("Herbs").insert();
        UUID oil = stores.product(store, "Amalia Pumpkin Seed Oil 200ml").category("Nuts").insert();
        UUID cookies = stores.product(store, "Cookies with Condensed Milk 180g").category("Milk").insert();

        enrichment.enrich(store.id());
        enrichment.rematch(store.code());

        Map.of(wheat, "wheat_groats", grass, "lemongrass", paste, "curry_paste",
                milk, "condensed_milk", seeds, "pumpkin_seeds").forEach((id, code) -> {
            assertThat(ingredientCode(id)).isEqualTo(code);
            assertThat(row(id)).containsEntry("match_status", "AUTO");
        });
        assertThat(row(rejected)).containsEntry("match_status", "REJECTED");
        for (UUID id : List.of(tea, oil, cookies)) {
            assertThat(row(id)).doesNotContainEntry("match_status", "AUTO");
        }
        assertThat(enrichment.rematch(store.code()).changed()).isZero();
    }

    @Test
    void uncertainRuleMatchIsSuggestedForModeration() {
        TestStores.Store store = stores.store();
        UUID beetroot = stores.product(store, "Steamed Beetroot 500g").insert();

        ProductEnrichmentService.Result result = enrichment.enrich(store.id());

        assertThat(row(beetroot)).containsEntry("match_status", "PENDING");
        assertThat(ingredientCode(beetroot)).isEqualTo("beetroot");
        assertThat((BigDecimal) row(beetroot).get("match_confidence")).isEqualByComparingTo("0.5");
        assertThat(classified).containsExactly("Steamed Beetroot 500g");
        assertThat(result.pending()).isEqualTo(1);
    }

    @Test
    void groceryRulesRequireAnUnambiguousNameAndDepartment() {
        TestStores.Store store = stores.store();
        UUID eggs = stores.product(store, "Michaelas Large Eggs X6 63-73").category("Dairy / Eggs").insert();
        UUID flour = stores.product(store, "Mitsides All Purpose Flour 1kg").category("Baking / Flour").insert();
        UUID onion = stores.product(store, "Fresh Spring Onion Alion 150g").category("Vegetables").insert();
        UUID leek = stores.product(store, "Leeks, ~1000 g").category("Vegetables").insert();
        UUID chocolate = stores.product(store, "Lacta Milk 200g").category("Sweets / Chocolates").insert();
        jdbc.update("UPDATE store_product SET brand = ? WHERE id = ?", "Lacta", chocolate);
        UUID dessert = stores.product(store, "Mevgal Greek Yogurt Strawberry 150g").category("Plain Yogurt").insert();
        UUID wrongShelf = stores.product(store, "Michaelas Large Eggs X6").category("Confectionery").insert();

        enrichment.enrich(store.id());

        assertThat(ingredientCode(eggs)).isEqualTo("egg");
        assertThat(ingredientCode(flour)).isEqualTo("flour");
        assertThat(ingredientCode(onion)).isEqualTo("green_onion");
        for (UUID id : List.of(eggs, flour, onion)) {
            assertThat(row(id)).containsEntry("match_status", "AUTO");
        }
        for (UUID id : List.of(chocolate, dessert, wrongShelf, leek)) {
            assertThat(row(id)).containsEntry("match_status", "PENDING");
        }
    }

    @Test
    void distinguishesMeatAndOffalFromPreparedFoodAndPetFood() {
        TestStores.Store store = stores.store();
        UUID wing = stores.product(store, "Nefeli Chicken Wings 600g").category("Fresh Poultry").insert();
        UUID liver = stores.product(store, "Fresh Beef Liver 350 g").category("Fresh Meat / Beef").insert();
        UUID frozen = stores.product(store, "Beef Liver Bio Bioalleva").category("Frozen").insert();
        UUID pate = stores.product(store, "Pedigree Pate Beef Liver 300g").category("Pet Food 🦴 / Dog Food").insert();
        UUID cat = stores.product(store, "Whiskas Beef 85g").category("Special offers").insert();
        jdbc.update("UPDATE store_product SET brand = 'Whiskas' WHERE id = ?", cat);
        UUID pet = stores.product(store, "Chicken Wings 600g").category("PETS 🐩 / DOGS").insert();
        UUID cooked = stores.product(store, "Whole Chicken").category("Ready to Eat / Rotisserie").insert();
        UUID snack = stores.product(store, "Nefeli Chicken Wings 600g").category("Snack Food").insert();
        UUID nuggets = stores.product(store, "Nefeli Chicken Breast Nuggets 600g").category("Fresh Poultry").insert();

        enrichment.enrich(store.id());

        assertThat(ingredientCode(wing)).isEqualTo("chicken_wing");
        assertThat(ingredientCode(liver)).isEqualTo("beef_liver");
        assertThat(ingredientCode(frozen)).isEqualTo("beef_liver");
        for (UUID id : List.of(wing, liver, frozen)) {
            assertThat(row(id)).containsEntry("match_status", "AUTO");
        }
        for (UUID id : List.of(cat, pet, cooked, snack, nuggets, pate)) {
            assertThat(row(id)).containsEntry("match_status", "PENDING");
        }
        assertThat(ingredientCode(cat)).isNull();
        assertThat(ingredientCode(pet)).isNull();
        assertThat(ingredientCode(pate)).isNull();
        assertThat(classified).doesNotContain("Whiskas Beef 85g", "Chicken Wings 600g");
    }

    @Test
    void rematchesSpecificGroceriesWithoutAcceptingFlavoursOrOtherDepartments() {
        TestStores.Store store = stores.store();
        UUID lamb = stores.product(store, "Mince Βio Of Lamb And Sheep 200g Biopolar").category("Frozen").insert();
        UUID stock = stores.product(store, "Frozen Brothe-Él Signature Organic Unsalted Veggie Broth, 1 L")
                .category("Local / Brothe-Él").insert();
        UUID fingers = stores.product(store, "Frou Frou Savoiardi 200g").category("Baking").insert();
        UUID sauce = stores.product(store, "Adjika Red 190g").category("Sauces").insert();
        UUID dairy = stores.product(store, "Ultra-Pasteurized Drinking Cream10% \"Galichina\" 200g")
                .category("Dairy products").insert();
        UUID coffee = stores.product(store, "Drinking Cream For Coffee \"Svalya\" Sterilized 10% 250ml")
                .category("Dairy products").insert();
        UUID bar = stores.product(store, "Papadopoulou Digestive Bar 28g").category("Biscuits").insert();
        UUID filled = stores.product(store, "Lotus Biscoff Cream150g").category("Biscuits").insert();
        UUID cubes = stores.product(store, "Veggie Broth Cubes").category("Frozen").insert();
        UUID flavour = stores.product(store, "Croutons With Adjika Flavor 70g").category("Snacks").insert();
        UUID pet = stores.product(store, "Mince Βio Of Lamb And Sheep 200g Biopolar").category("Pet food").insert();
        enrichment.enrich(store.id());
        enrichment.rematch(store.code());
        Map.of(lamb, "minced_lamb", stock, "vegetable_broth", fingers, "savoiardi",
                sauce, "adjika", dairy, "cream_10", coffee, "cream_10").forEach((id, code) -> {
            assertThat(ingredientCode(id)).isEqualTo(code);
            assertThat(row(id)).containsEntry("match_status", "AUTO");
        });
        for (UUID id : List.of(bar, filled, cubes, flavour, pet)) {
            assertThat(row(id)).doesNotContainEntry("match_status", "AUTO");
        }
    }

    @Test
    void rematchesChickpeaPreparationsPitaAndSesamePaste() {
        TestStores.Store store = stores.store();
        UUID dry = stores.product(store, "Mitsides Large Chickpeas 500g").category("Pulses & Legumes").insert();
        UUID can = stores.product(store, "CAMPAGNA Chickpeas 400g").category("Canned Food").insert();
        UUID ready = stores.product(store, "Halvatzi Steam Chickpeas 300gr").category("Pulses").insert();
        UUID bread = stores.product(store, "K3 Greek Pita Bread 10cm X8 360g").category("Bakery").insert();
        UUID paste = stores.product(store, "Armeftis White Tahini 240gr").category("Tahini & Halvas").insert();
        UUID dip = stores.product(store, "Ambrosia Tahini 250g").category("Chilled Dips").insert();
        UUID unknown = stores.product(store, "Chickpeas 400g").category("Canned / Legumes").insert();
        UUID frozen = stores.product(store, "Chickpeas 500g").category("Frozen / Legumes").insert();
        enrichment.enrich(store.id());
        enrichment.rematch(store.code());
        Map.of(dry, "chickpeas_dry", can, "chickpeas_canned", ready, "chickpeas_cooked",
                bread, "pita", paste, "tahini").forEach((id, code) -> {
            assertThat(ingredientCode(id)).isEqualTo(code);
            assertThat(row(id)).containsEntry("match_status", "AUTO");
        });
        for (UUID id : List.of(dip, unknown, frozen)) {
            assertThat(row(id)).doesNotContainEntry("match_status", "AUTO");
        }
    }

    @Test
    void distinguishesMilkCreamFatContentFromSourCream() {
        TestStores.Store store = stores.store();
        UUID cream = stores.product(store, "MEGGLE Milk Cream 20% Fat 250ml").category("Chilled / Milk Creams").insert();
        UUID light = stores.product(store, "Meggle Dairy Cream 10% 250ml").category("Chilled Dairy").insert();
        UUID cooking = stores.product(store, "ALAMBRA Cooking Cream 23% Fat 200 ml").category("Chilled / Milk Creams").insert();
        UUID vegetable = stores.product(store, "ALAMBRA Vegetable Cooking Cream 23% Fat 500 ml")
                .category("Chilled / Milk Creams").insert();
        UUID ghee = stores.product(store, "Khanum Butter Ghee 500gr").category("Dairy / Butter").insert();
        UUID sour = stores.product(store, "Meggle Sour Cream 20% 200g").category("Chilled Dairy / Sour Cream").insert();
        enrichment.enrich(store.id());
        assertThat(ingredientCode(cream)).isEqualTo("cream_20");
        assertThat(ingredientCode(light)).isEqualTo("cream_10");
        assertThat(row(cream)).containsEntry("match_status", "AUTO");
        assertThat(ingredientCode(sour)).isNotEqualTo("cream_20");
        assertThat(ingredientCode(cooking)).isEqualTo("cream_23");
        assertThat(ingredientCode(vegetable)).isNotEqualTo("cream_23");
        assertThat(ingredientCode(ghee)).isEqualTo("ghee");
        for (UUID id : List.of(cooking, ghee)) {
            assertThat(row(id)).containsEntry("match_status", "AUTO");
        }
    }

    @Test
    void leavesGapsInTheDictionaryAndExcludedSpiritsWithoutMisleadingSuggestions() {
        TestStores.Store store = stores.store();
        UUID nuts = stores.product(store, "Serano Cashew Nuts 200g").category("Nuts").insert();
        UUID cocoa = stores.product(store, "Ion Cocoa Powder 125g").category("Baking").insert();
        UUID leeks = stores.product(store, "Fresh Leeks").category("Vegetables").insert();
        UUID liqueur = stores.product(store, "Baileys 1L").category("Beer, Wine & Spirits🍷 / Wines").insert();
        UUID dry = stores.product(store, "Dry Red Wine 750ml").category("Beer, Wine & Spirits🍷 / Wines")
                .match("wine_red_dry", "AUTO", "1").insert();
        enrichment.enrich(store.id());
        enrichment.rematch(store.code());
        assertThat(ingredientCode(dry)).isEqualTo("wine_red_dry");
        assertThat(row(dry)).containsEntry("match_status", "AUTO");
        for (UUID id : List.of(nuts, cocoa, leeks, liqueur)) {
            assertThat(row(id)).containsEntry("match_status", "PENDING").containsEntry("ingredient_id", null);
        }
    }

    @Test
    void reviewedNameNeedsTheRightDepartmentAndAllWords() {
        TestStores.Store store = stores.store();
        UUID rice = stores.product(store, "TILDA Basmati Rice, 1 kg").category("Pantry / Rice").insert();
        UUID dish = stores.product(store, "Tilda Basmati Rice with Curry 250g").category("Pantry / Rice").insert();
        UUID wrongShelf = stores.product(store, "Tilda Basmati Rice 250g").category("Cakes").insert();
        UUID extra = stores.product(store, "Tilda Basmati Rice 250g").category("Pet Products / Rice").insert();
        enrichment.enrich(store.id());
        assertThat(row(rice)).containsEntry("match_status", "AUTO");
        assertThat(ingredientCode(rice)).isEqualTo("rice");
        for (UUID id : List.of(dish, wrongShelf, extra)) {
            assertThat(row(id)).containsEntry("match_status", "PENDING");
        }
    }

    @Test
    void nonFoodProductsAreNotMatched() {
        TestStores.Store store = stores.store();
        UUID dishwasherSalt = stores.product(store, "Somat Salt 1.5kg").category("Home & Cleaning / DISHWASHING").insert();
        UUID salt = stores.product(store, "Salt 1kg").category("Pantry / SALT").insert();

        ProductEnrichmentService.Result result = enrichment.enrich(store.id());

        assertThat(row(dishwasherSalt)).containsEntry("match_status", null).containsEntry("ingredient_id", null);
        assertThat(ingredientCode(salt)).isEqualTo("salt");
        assertThat(result.auto()).isEqualTo(1);
        assertThat(result.pending()).isZero();
        assertThat(classified).isEmpty();
    }

    @Test
    void similarWordFormsAreNotSureEnough() {
        TestStores.Store store = stores.store();
        // "Shrimps" ~ "shrimp" by a similar word form only (here a pasta shape)
        UUID shrimps = stores.product(store, "Shrimps 500g").insert();

        enrichment.enrich(store.id());

        assertThat(row(shrimps)).containsEntry("match_status", "PENDING");
        assertThat(ingredientCode(shrimps)).isEqualTo("shrimp");
    }

    @Test
    void processedManualAndDeletedProductsAreNotTouched() {
        TestStores.Store store = stores.store();
        UUID confirmed = stores.product(store, "Rice 1kg").nameEn("Rice 1kg").match("pasta", "CONFIRMED", "1").insert();
        UUID rejected = stores.product(store, "Feta 200g").nameEn("Feta 200g").match(null, "REJECTED", null).insert();
        UUID auto = stores.product(store, "Tomatoes").nameEn("Tomatoes").match("beetroot", "AUTO", "0.9").insert();
        UUID deleted = stores.product(store, "Rice 500g").deleted().insert();

        ProductEnrichmentService.Result result = enrichment.enrich(store.id());

        assertThat(result).isEqualTo(new ProductEnrichmentService.Result(0, 0, 0));
        assertThat(ingredientCode(confirmed)).isEqualTo("pasta");
        assertThat(row(rejected)).containsEntry("match_status", "REJECTED").containsEntry("ingredient_id", null);
        assertThat(ingredientCode(auto)).isEqualTo("beetroot");
        assertThat(row(deleted)).containsEntry("match_status", null).containsEntry("name_en", null);
    }

    @Test
    void rematchUpdatesAutomaticDecisionsAndKeepsManualOnes() {
        TestStores.Store store = stores.store();
        UUID wrongAuto = stores.product(store, "Tomatoes").nameEn("Tomatoes").match("beetroot", "AUTO", "0.9").insert();
        UUID noSuggestion = stores.product(store, "Rice 1kg").nameEn("Rice 1kg").match(null, "PENDING", null).insert();
        UUID uncertain = stores.product(store, "Steamed Beetroot 500g").nameEn("Steamed Beetroot 500g")
                .match("beetroot", "PENDING", "0.5").insert();
        UUID confirmed = stores.product(store, "Rice 2kg").nameEn("Rice 2kg").match("pasta", "CONFIRMED", "1").insert();
        UUID rejected = stores.product(store, "Feta 200g").nameEn("Feta 200g").match(null, "REJECTED", null).insert();
        UUID neverMatched = stores.product(store, "Rice 500g").insert();
        UUID deleted = stores.product(store, "Rice 250g").nameEn("Rice 250g").match(null, "PENDING", null).deleted().insert();
        UUID nonFood = stores.product(store, "Somat Salt 1.5kg").nameEn("Somat Salt 1.5kg")
                .category("Home & Cleaning / DISHWASHING").match(null, "PENDING", null).insert();

        ProductEnrichmentService.RematchResult result = enrichment.rematch();

        assertThat(row(wrongAuto)).containsEntry("match_status", "AUTO");
        assertThat(ingredientCode(wrongAuto)).isEqualTo("tomato");
        assertThat((BigDecimal) row(wrongAuto).get("match_confidence")).isEqualByComparingTo("1");
        assertThat(row(noSuggestion)).containsEntry("match_status", "AUTO");
        assertThat(ingredientCode(noSuggestion)).isEqualTo("rice");
        assertThat(row(uncertain)).containsEntry("match_status", "PENDING");
        assertThat(ingredientCode(confirmed)).isEqualTo("pasta");
        assertThat(row(confirmed)).containsEntry("match_status", "CONFIRMED");
        assertThat(row(rejected)).containsEntry("match_status", "REJECTED").containsEntry("ingredient_id", null);
        assertThat(row(neverMatched)).containsEntry("match_status", null).containsEntry("ingredient_id", null);
        assertThat(row(deleted)).containsEntry("match_status", "PENDING").containsEntry("ingredient_id", null);
        assertThat(row(nonFood)).containsEntry("match_status", "PENDING").containsEntry("ingredient_id", null);
        assertThat(result.changed()).isGreaterThanOrEqualTo(2);
        // the classifier is asked again only where the rules are not sure
        assertThat(classified).contains("Steamed Beetroot 500g").doesNotContain("Tomatoes", "Rice 1kg", "Rice 2kg");

        ProductEnrichmentService.RematchResult again = enrichment.rematch();

        assertThat(again.changed()).as("a repeated run changes nothing").isZero();
        assertThat(again.products()).isEqualTo(result.products());
        assertThat(ingredientCode(wrongAuto)).isEqualTo("tomato");
        assertThat(ingredientCode(uncertain)).isEqualTo("beetroot");
    }

    @Test
    void rematchPicksUpIngredientsAddedToTheDictionary() {
        TestStores.Store store = stores.store();
        UUID product = stores.product(store, "Zzyzx Root 300g").nameEn("Zzyzx Root 300g").match(null, "PENDING", null).insert();
        jdbc.update("""
                INSERT INTO ingredient_alias (ingredient_id, locale, alias)
                SELECT id, 'en', 'zzyzx root' FROM ingredient WHERE code = 'beetroot'""");
        try {
            enrichment.rematch();

            assertThat(row(product)).containsEntry("match_status", "AUTO");
            assertThat(ingredientCode(product)).isEqualTo("beetroot");
        } finally {
            jdbc.update("DELETE FROM ingredient_alias WHERE alias = 'zzyzx root'");
        }
    }

    @Test
    void concurrentEnrichmentsOfAStoreDoNotDeadlock() throws Exception {
        TestStores.Store store = stores.store();
        for (int i = 0; i < 1500; i++) {
            stores.product(store, "Rice " + i + "g").insert();
        }
        ExecutorService pool = Executors.newFixedThreadPool(3);
        try {
            List<Future<ProductEnrichmentService.Result>> runs = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                runs.add(pool.submit(() -> enrichment.enrich(store.id())));
            }
            int auto = 0;
            for (Future<ProductEnrichmentService.Result> run : runs) {
                auto += run.get(60, TimeUnit.SECONDS).auto();
            }
            assertThat(auto).as("every product is matched exactly once").isEqualTo(1500);
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM store_product WHERE store_id = ? AND match_status = 'AUTO'",
                Integer.class, store.id())).isEqualTo(1500);
    }

    private Map<String, Object> row(UUID productId) {
        return jdbc.queryForMap("SELECT * FROM store_product WHERE id = ?", productId);
    }

    private String ingredientCode(UUID productId) {
        return jdbc.queryForObject("""
                SELECT i.code FROM store_product p LEFT JOIN ingredient i ON i.id = p.ingredient_id WHERE p.id = ?""",
                String.class, productId);
    }
}
