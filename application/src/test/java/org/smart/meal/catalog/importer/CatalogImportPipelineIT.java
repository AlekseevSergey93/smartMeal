package org.smart.meal.catalog.importer;

import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.smart.meal.TestcontainersConfiguration;
import org.smart.meal.catalog.RecipeStatus;
import org.smart.meal.catalog.Tag;
import org.smart.meal.catalog.domain.RawRecipe;
import org.smart.meal.catalog.domain.RawRecipeRepository;
import org.smart.meal.catalog.domain.Recipe;
import org.smart.meal.catalog.domain.RecipeRepository;
import org.smart.meal.i18n.AppLocale;
import org.smart.meal.i18n.MachineTranslator;
import org.smart.meal.i18n.TranslationService;
import org.smart.meal.nutrition.FoodNutrients;
import org.smart.meal.nutrition.FoodNutrientsSource;
import org.smart.meal.nutrition.NutritionFacts;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end import pipeline on a real PostgreSQL: crawl (stubbed HTTP) → parse → nutrients (stubbed
 * FDC) → dedup → translate (fake engine) → images, then the REST API in both locales.
 * Tests are ordered: each stage builds on the previous one.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, CatalogImportPipelineIT.Stubs.class})
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class CatalogImportPipelineIT {

    private static final String BASE = "https://eda.rambler.ru";
    private static final String OMELET = BASE + "/recepty/zavtraki/omlet-s-pomidorami-i-syrom-100001";
    private static final String OMELET_DUPLICATE = BASE + "/recepty/zavtraki/omlet-s-pomidorami-i-syrom-100002";
    private static final String SOUP = BASE + "/recepty/supy/sup-s-zagadochnoy-travoy-100003";
    private static final String ARTICLE_LIKE = BASE + "/recepty/zavtraki/bez-recepta-100004";
    private static final Path IMAGES_DIR = createTempDir();
    private static final Path REPORTS_DIR = createTempDir();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("smartmeal.catalog.images.dir", IMAGES_DIR::toString);
        registry.add("smartmeal.catalog.import.report-dir", REPORTS_DIR::toString);
        registry.add("smartmeal.catalog.import.request-interval", () -> "0s");
        // only eda.ru is stubbed: the test does not depend on the sources enabled in application.yml
        registry.add("smartmeal.catalog.import.sources", () -> "EDA_RU");
    }

    @Autowired
    private CatalogImportRunner runner;
    @Autowired
    private StubHttpFetcher http;
    @Autowired
    private CountingTranslator translator;
    @Autowired
    private TranslationService translationService;
    @Autowired
    private RawRecipeRepository rawRecipes;
    @Autowired
    private RecipeRepository recipes;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private TransactionTemplate transactions;
    @Autowired
    private MockMvc mockMvc;

    @Test
    @Order(1)
    void referenceDataAndIngredientDictionaryAreSeeded() {
        assertThat(count("cuisine")).isEqualTo(10);
        assertThat(count("tag_i18n")).isEqualTo(16);
        assertThat(count("equipment_i18n")).isEqualTo(14);
        assertThat(count("meal_category_i18n")).isEqualTo(20);
        assertThat(count("ingredient")).isGreaterThan(100);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ingredient i WHERE NOT EXISTS "
                + "(SELECT 1 FROM ingredient_i18n t WHERE t.ingredient_id = i.id AND t.locale = 'ru')", Integer.class))
                .as("every ingredient has a RU name").isZero();
        assertThat(jdbc.queryForObject("SELECT diet FROM ingredient WHERE code = 'honey'", String.class)).isEqualTo("VEGETARIAN");
        assertThat(jdbc.queryForObject("SELECT diet FROM ingredient WHERE code = 'broth'", String.class)).isEqualTo("NON_VEGETARIAN");
    }

    @Test
    @Order(2)
    void crawlStoresRawJsonLdAndDoesNotDownloadPagesTwice() throws IOException {
        runner.run(ImportStage.CRAWL);

        assertThat(rawRecipes.findByUrl(OMELET)).get().satisfies(raw -> {
            assertThat(raw.getStatus()).isEqualTo(RawRecipe.Status.FETCHED);
            // stored as jsonb: a JSON object (not an escaped string), whitespace normalized by PostgreSQL
            assertThat(jdbc.queryForObject("SELECT payload ->> '@type' FROM raw_recipe WHERE url = ?", String.class, OMELET))
                    .isEqualTo("Recipe");
            assertThat(raw.getPayload()).contains("Омлет с помидорами и сыром");
        });
        assertThat(rawRecipes.findByUrl(ARTICLE_LIKE)).get()
                .extracting(RawRecipe::getStatus).isEqualTo(RawRecipe.Status.NO_RECIPE);
        assertThat(rawRecipes.count()).isEqualTo(4);
        assertThat(http.requests(BASE + "/sitemap/map_ArticlePagesGroup_https_0.xml.gz"))
                .as("non-recipe sitemaps are skipped").isZero();
        assertThat(http.requests(BASE + "/journal/not-a-recipe")).isZero();

        runner.run(ImportStage.CRAWL);

        assertThat(http.requests(OMELET)).isEqualTo(1);
        assertThat(http.requests(ARTICLE_LIKE)).isEqualTo(1);
        assertThat(rawRecipes.count()).isEqualTo(4);
    }

    @Test
    @Order(3)
    void parseCreatesRecipesWithIngredientsPerPortion() throws IOException {
        runner.run(ImportStage.PARSE);

        Recipe omelet = recipe(OMELET);
        assertThat(omelet.getCode()).isEqualTo("omlet_s_pomidorami_i_syrom_100001");
        assertThat(omelet.getServings()).isEqualTo(2);
        assertThat(omelet.getIngredients()).hasSize(6).allMatch(i -> i.isMatched());
        assertThat(omelet.getIngredients().get(0).getGramsPerPortion()).isEqualByComparingTo("100"); // 4 eggs × 50 g / 2
        assertThat(omelet.getIngredients().get(3).getGramsPerPortion()).isEqualByComparingTo("7.10"); // 14.2 g / 2
        assertThat(omelet.getSteps()).hasSize(3);
        // no nutrients yet: incomplete
        assertThat(omelet.getStatus()).isEqualTo(RecipeStatus.IMPORTED);
        assertThat(omelet.getKcalPortion()).isNull();

        Recipe soup = recipe(SOUP);
        assertThat(soup.getIngredients()).filteredOn(i -> !i.isMatched())
                .extracting(i -> i.getOriginalText()).containsExactly("Загадочная трава, 1 пучок");
        assertThat(rawRecipes.findByUrl(SOUP)).get().extracting(RawRecipe::getStatus).isEqualTo(RawRecipe.Status.PARSED);
    }

    @Test
    @Order(4)
    void nutrientsStageFillsIngredientsAndActivatesCompleteRecipes() throws IOException {
        runner.run(ImportStage.NUTRIENTS);

        Recipe omelet = recipe(OMELET);
        // Stub FDC gives 100 kcal / 100 g for each food. One portion weighs 100 + 120 + 25 + 7.10 g.
        assertThat(omelet.getKcalPortion()).isEqualByComparingTo("252.10");
        assertThat(omelet.getStatus()).as("|252.10 - 300| / 300 < 25%").isEqualTo(RecipeStatus.ACTIVE);
        assertThat(omelet.getTags()).containsExactlyInAnyOrder(
                Tag.VEGETARIAN, Tag.GLUTEN_FREE, Tag.QUICK, Tag.HIGH_PROTEIN, Tag.LOW_CARB);

        assertThat(recipe(SOUP).getStatus()).as("unmatched ingredient").isEqualTo(RecipeStatus.IMPORTED);
        assertThat(jdbc.queryForObject("SELECT nutrient_source FROM ingredient WHERE code = 'water'", String.class))
                .as("manual nutrients are not replaced").isEqualTo("MANUAL");
    }

    @Test
    @Order(5)
    void dedupLinksDuplicateToTheMoreCompleteRecipe() throws IOException {
        runner.run(ImportStage.DEDUP);

        assertThat(recipe(OMELET_DUPLICATE).getDuplicateOf()).isEqualTo(recipe(OMELET).getId());
        assertThat(recipe(OMELET).getDuplicateOf()).isNull();
        assertThat(recipe(SOUP).getDuplicateOf()).isNull();
    }

    @Test
    @Order(6)
    void apiFallsBackToSourceLanguageBeforeTranslation() throws Exception {
        mockMvc.perform(get("/api/v1/recipes/{id}", recipe(OMELET).getId()).header("Accept-Language", "en"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.locale").value("ru"))
                .andExpect(jsonPath("$.title").value("Омлет с помидорами и сыром"))
                // reference data and canonical ingredients are translated regardless
                .andExpect(jsonPath("$.category.name").value("Breakfast"))
                .andExpect(jsonPath("$.ingredients[0].name").value("Egg"));
    }

    @Test
    @Order(7)
    void translateStageAddsTranslationsAndCachesThem() throws IOException {
        runner.run(ImportStage.TRANSLATE);

        Recipe omelet = recipe(OMELET);
        assertThat(omelet.text(AppLocale.EN)).get()
                .satisfies(t -> assertThat(t.getTitle()).isEqualTo("[en] Омлет с помидорами и сыром"));
        assertThat(count("translation_cache")).isPositive();

        int engineCalls = translator.calls.get();
        List<Optional<String>> cached = translationService.translate(
                List.of("Взбить яйца с солью и перцем."), AppLocale.RU, AppLocale.EN);
        assertThat(cached).containsExactly(Optional.of("[en] Взбить яйца с солью и перцем."));
        assertThat(translator.calls.get()).as("served from cache").isEqualTo(engineCalls);

        runner.run(ImportStage.TRANSLATE);
        assertThat(translator.calls.get()).as("nothing left to translate").isEqualTo(engineCalls);
    }

    @Test
    @Order(8)
    void imagesStageDownloadsPhotosToLocalStorage() throws Exception {
        runner.run(ImportStage.IMAGES);

        Recipe omelet = recipe(OMELET);
        assertThat(omelet.getImagePath()).startsWith("recipes/omlet_s_pomidorami_i_syrom_100001/main-")
                .endsWith(".webp");
        assertThat(WebpCodec.verify(Files.readAllBytes(IMAGES_DIR.resolve(omelet.getImagePath()))))
                .isEqualTo(new WebpCodec.Size(3, 3));
        assertThat(IMAGES_DIR.resolve(omelet.getImagePath())).exists();
        assertThat(IMAGES_DIR.resolve("recipes/omlet_s_pomidorami_i_syrom_100001/step-3.jpg")).doesNotExist();
        assertThat(IMAGES_DIR.resolve(recipe(SOUP).getImagePath())).hasSameBinaryContentAs(
                IMAGES_DIR.resolve(omelet.getImagePath()));
        runner.run(ImportStage.IMAGES);
        assertThat(http.requests("https://img.example/eda/omelet.jpg")).isOne();
        assertThat(http.requests("https://img.example/eda/omelet2.jpg")).isOne();
        for (int step = 1; step <= 3; step++) {
            assertThat(http.requests("https://img.example/eda/step" + step + ".jpg")).isZero();
        }

        mockMvc.perform(get("/media/" + omelet.getImagePath()))
                .andExpect(status().isOk());
    }

    @Test
    @Order(9)
    void matchingReportListsUnmatchedNamesWithoutChangingTheCatalog() throws IOException {
        String catalogBefore = catalogFingerprint();

        runner.run(ImportStage.MATCHING_REPORT);

        assertThat(catalogFingerprint()).isEqualTo(catalogBefore);
        try (var files = Files.list(REPORTS_DIR)) {
            Path report = files.filter(f -> f.getFileName().toString().startsWith("unmatched-ingredients-"))
                    .findFirst().orElseThrow();
            assertThat(Files.readAllLines(report, StandardCharsets.UTF_8)).containsExactly(
                    "name,lines,recipes,example",
                    "загадочная трава,1,1,\"Загадочная трава, 1 пучок\"");
        }
        try (var files = Files.list(REPORTS_DIR)) {
            Path report = files.filter(f -> f.getFileName().toString().startsWith("unweighed-ingredients-"))
                    .findFirst().orElseThrow();
            assertThat(Files.readAllLines(report, StandardCharsets.UTF_8))
                    .first().isEqualTo("ingredient,unit,lines,recipes,example");
        }
    }

    private String catalogFingerprint() {
        return jdbc.queryForObject("""
                SELECT (SELECT count(*) || '/' || max(updated_at) FROM recipe) || '|'
                    || (SELECT string_agg(status || coalesce(parsed_at::text, ''), ',' ORDER BY url) FROM raw_recipe)
                """, String.class);
    }

    @Test
    @Order(10)
    void listsRecipesInRequestedLocaleWithFilters() throws Exception {
        mockMvc.perform(get("/api/v1/recipes").header("Accept-Language", "ru-RU,ru;q=0.9"))
                .andExpect(status().isOk())
                .andExpect(header().string("Vary", "Accept-Language"))
                .andExpect(jsonPath("$.totalElements").value(2)) // duplicate excluded by default
                .andExpect(jsonPath("$.content[*].title").value(containsInAnyOrder(
                        "Омлет с помидорами и сыром", "Суп с загадочной травой")))
                .andExpect(jsonPath("$.content[*].locale").value(containsInAnyOrder("ru", "ru")));

        mockMvc.perform(get("/api/v1/recipes").header("Accept-Language", "en"))
                .andExpect(jsonPath("$.content[*].title").value(hasItem("[en] Омлет с помидорами и сыром")));

        mockMvc.perform(get("/api/v1/recipes").param("includeDuplicates", "true"))
                .andExpect(jsonPath("$.totalElements").value(3));
        mockMvc.perform(get("/api/v1/recipes").param("tag", "VEGETARIAN").param("tag", "QUICK"))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].code").value("omlet_s_pomidorami_i_syrom_100001"));
        mockMvc.perform(get("/api/v1/recipes").param("category", "SOUP"))
                .andExpect(jsonPath("$.content[*].code").value(containsInAnyOrder("sup_s_zagadochnoy_travoy_100003")));
        mockMvc.perform(get("/api/v1/recipes").param("q", "ОМЛЕТ"))
                .andExpect(jsonPath("$.totalElements").value(1));
        mockMvc.perform(get("/api/v1/recipes").param("excludeAllergen", "EGGS"))
                .andExpect(jsonPath("$.content[*].code").value(not(hasItem("omlet_s_pomidorami_i_syrom_100001"))));
        mockMvc.perform(get("/api/v1/recipes").param("status", "ACTIVE"))
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    @Order(11)
    void recipeCardHasStepsAndIngredientsPerPortionInEnglish() throws Exception {
        mockMvc.perform(get("/api/v1/recipes/{id}", recipe(OMELET).getId()).header("Accept-Language", "en"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.locale").value("en"))
                .andExpect(jsonPath("$.cuisine.name").value("French"))
                .andExpect(jsonPath("$.difficulty").value("EASY"))
                .andExpect(jsonPath("$.nutrition.kcal").value(252.10))
                .andExpect(jsonPath("$.sourceKcal").value(300))
                .andExpect(jsonPath("$.allergens").value(containsInAnyOrder("EGGS", "LACTOSE")))
                .andExpect(jsonPath("$.equipment[*].name").value(containsInAnyOrder("Knife", "Frying pan")))
                .andExpect(jsonPath("$.imageUrl").value("/media/" + recipe(OMELET).getImagePath()))
                .andExpect(jsonPath("$.ingredients[0].ingredientCode").value("egg"))
                .andExpect(jsonPath("$.ingredients[0].quantity").value(2))   // 4 eggs for 2 portions
                .andExpect(jsonPath("$.ingredients[0].unit").value("PIECE"))
                .andExpect(jsonPath("$.ingredients[0].grams").value(100.0))
                .andExpect(jsonPath("$.ingredients[4].name").value("Salt"))
                .andExpect(jsonPath("$.ingredients[4].toTaste").value(true))
                .andExpect(jsonPath("$.ingredients[4].staple").value(true))
                .andExpect(jsonPath("$.steps[0].number").value(1))
                .andExpect(jsonPath("$.steps[0].text").value("[en] Взбить яйца с солью и перцем."))
                .andExpect(jsonPath("$.steps[0].imageUrl").doesNotExist());

        mockMvc.perform(get("/api/v1/recipes/{id}", recipe(OMELET).getId()).header("Accept-Language", "ru"))
                .andExpect(jsonPath("$.title").value("Омлет с помидорами и сыром"))
                .andExpect(jsonPath("$.ingredients[0].name").value("Яйцо"))
                .andExpect(jsonPath("$.equipment[*].name").value(containsInAnyOrder("Нож", "Сковорода")));
    }

    @Test
    @Order(12)
    void ingredientsAreScaledToRequestedServings() throws Exception {
        mockMvc.perform(get("/api/v1/recipes/{id}/ingredients", recipe(OMELET).getId()).param("servings", "3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].quantity").value(6))
                .andExpect(jsonPath("$[0].grams").value(300.0))
                .andExpect(jsonPath("$[2].grams").value(75.0))
                .andExpect(jsonPath("$[3].quantity").value(1.5))
                .andExpect(jsonPath("$[3].unit").value("TBSP"))
                .andExpect(jsonPath("$[3].grams").value(21.3));
    }

    @Test
    @Order(13)
    void referencesAndErrors() throws Exception {
        mockMvc.perform(get("/api/v1/catalog/references").header("Accept-Language", "ru"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mealCategories[0].code").value("BREAKFAST"))
                .andExpect(jsonPath("$.mealCategories[0].name").value("Завтрак"))
                .andExpect(jsonPath("$.tags.length()").value(8));

        mockMvc.perform(get("/api/v1/recipes/{id}", "00000000-0000-0000-0000-000000000000"))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/recipes").param("size", "1000"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/recipes").param("category", "BRUNCH"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @Order(14)
    void reparsePreservesConvertedCover() {
        String path = recipe(OMELET).getImagePath();
        runner.run(ImportStage.REPARSE);
        assertThat(recipe(OMELET).getImagePath()).isEqualTo(path);
    }

    private Recipe recipe(String sourceUrl) {
        return transactions.execute(tx -> {
            Recipe recipe = recipes.findBySourceUrl(sourceUrl).orElseThrow();
            org.hibernate.Hibernate.initialize(recipe.getIngredients());
            org.hibernate.Hibernate.initialize(recipe.getSteps());
            org.hibernate.Hibernate.initialize(recipe.getTags());
            org.hibernate.Hibernate.initialize(recipe.getTexts());
            return recipe;
        });
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
    }

    private static Path createTempDir() {
        try {
            return Files.createTempDirectory("smartmeal-images");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // ------------------------------------------------------------------------------------------
    // Stubs for external systems
    // ------------------------------------------------------------------------------------------

    @TestConfiguration(proxyBeanMethods = false)
    static class Stubs {

        @Bean
        @Primary
        StubHttpFetcher stubHttpFetcher() throws IOException {
            StubHttpFetcher stub = new StubHttpFetcher();
            stub.put(BASE + "/sitemap-index.xml", """
                    <?xml version="1.0" encoding="utf-8"?>
                    <sitemapindex xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
                      <sitemap><loc>https://eda.rambler.ru/sitemap/map_ArticlePagesGroup_https_0.xml.gz</loc></sitemap>
                      <sitemap><loc>https://eda.rambler.ru/sitemap/map_RecipePagesGroup_https_0.xml.gz</loc></sitemap>
                    </sitemapindex>
                    """.getBytes(StandardCharsets.UTF_8));
            stub.put(BASE + "/sitemap/map_RecipePagesGroup_https_0.xml.gz", gzip("""
                    <?xml version="1.0" encoding="utf-8"?>
                    <urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
                      <url><loc>%s</loc></url>
                      <url><loc>%s</loc></url>
                      <url><loc>%s</loc></url>
                      <url><loc>%s</loc></url>
                      <url><loc>https://eda.rambler.ru/journal/not-a-recipe</loc></url>
                    </urlset>
                    """.formatted(OMELET, OMELET_DUPLICATE, SOUP, ARTICLE_LIKE)));
            stub.put(OMELET, fixture("eda/omelet.html"));
            stub.put(OMELET_DUPLICATE, fixture("eda/omelet-duplicate.html"));
            stub.put(SOUP, fixture("eda/soup-unmatched.html"));
            stub.put(ARTICLE_LIKE, fixture("eda/no-recipe.html"));
            return stub;
        }

        @Bean
        @Primary
        FoodNutrientsSource stubFoodNutrientsSource() {
            NutritionFacts per100g = new NutritionFacts(new BigDecimal("100"), new BigDecimal("10"), new BigDecimal("5"),
                    new BigDecimal("4"), BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ZERO);
            return new FoodNutrientsSource() {
                @Override
                public Optional<FoodNutrients> findById(String sourceId) {
                    return Optional.of(new FoodNutrients(sourceId, "stub", per100g));
                }

                @Override
                public Optional<FoodNutrients> search(String query) {
                    return Optional.of(new FoodNutrients("stub-" + query.hashCode(), query, per100g));
                }
            };
        }

        @Bean
        @Primary
        CountingTranslator countingTranslator() {
            return new CountingTranslator();
        }

        private static byte[] fixture(String path) throws IOException {
            return JsonLdRecipeParsingTest.fixture(path).getBytes(StandardCharsets.UTF_8);
        }

        private static byte[] gzip(String text) throws IOException {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (GZIPOutputStream gz = new GZIPOutputStream(out)) {
                gz.write(text.getBytes(StandardCharsets.UTF_8));
            }
            return out.toByteArray();
        }
    }

    /** Serves registered URLs, any https://img.example/ image, and 404 otherwise; counts requests. */
    static class StubHttpFetcher implements HttpFetcher {

        private final Map<String, byte[]> pages = new HashMap<>();
        private final Map<String, AtomicInteger> requests = new ConcurrentHashMap<>();

        void put(String url, byte[] body) {
            pages.put(url, body);
        }

        int requests(String url) {
            return requests.getOrDefault(url, new AtomicInteger()).get();
        }

        @Override
        public Response fetch(URI uri) throws IOException {
            String url = uri.toString();
            requests.computeIfAbsent(url, u -> new AtomicInteger()).incrementAndGet();
            if (url.startsWith("https://img.example/")) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                ImageIO.write(new BufferedImage(3, 3, BufferedImage.TYPE_INT_RGB), "jpg", out);
                return new Response(200, out.toByteArray(), "image/jpeg");
            }
            byte[] body = pages.get(url);
            return body == null ? new Response(404, new byte[0], null) : new Response(200, body, "text/html");
        }
    }

    /** RU→EN fake translation engine: prefixes texts with "[en] ". */
    static class CountingTranslator implements MachineTranslator {

        final AtomicInteger calls = new AtomicInteger();

        @Override
        public List<Optional<String>> translate(List<String> texts, AppLocale from, AppLocale to) {
            calls.incrementAndGet();
            return texts.stream().map(t -> Optional.of("[" + to.code() + "] " + t)).toList();
        }
    }
}
