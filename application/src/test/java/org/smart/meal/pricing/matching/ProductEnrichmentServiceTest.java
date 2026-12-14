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
