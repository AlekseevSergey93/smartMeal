package org.smart.meal.pricing.matching;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.smart.meal.TestcontainersConfiguration;
import org.smart.meal.catalog.RecipeIngredientQuery;
import org.smart.meal.i18n.AppLocale;
import org.smart.meal.optimization.domain.CartOptimizer;
import org.smart.meal.optimization.domain.CartPlan;
import org.smart.meal.pricing.StoreOffer;
import org.smart.meal.pricing.StoreOfferQuery;
import org.smart.meal.pricing.StoreOffers;
import org.smart.meal.pricing.cost.PriceRecalculationService;
import org.smart.meal.pricing.cost.RecipeCostCache;
import org.smart.meal.shopping.PurchaseItem;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** Opt-in pilot with the store data exported by db/maintenance/matching_snapshot.sql. */
@SpringBootTest(properties = "spring.application.name=matching-pilot")
@Import(TestcontainersConfiguration.class)
@EnabledIfEnvironmentVariable(named = "SMARTMEAL_PRODUCT_SNAPSHOT", matches = ".+")
@DirtiesContext
@Transactional
class ProductMatchingPilotTest {

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ProductEnrichmentService enrichment;
    @Autowired
    private StoreOfferQuery offers;
    @Autowired
    private PriceRecalculationService recalculation;
    @Autowired
    private RecipeIngredientQuery recipes;
    @Autowired
    private RecipeCostCache cache;

    @Test
    void rematchSnapshot() throws Exception {
        load("SMARTMEAL_PRODUCT_SNAPSHOT", batch -> jdbc.update("""
                    INSERT INTO store_product (id, store_id, external_id, name_original, name_en, brand, category,
                        available, pack_qty, pack_unit, regular_price, promo_price, promo_until, match_status,
                        match_confidence, ingredient_id, is_deleted, first_seen_at, last_seen_at)
                    SELECT gen_random_uuid(), s.id, gen_random_uuid(), p.name_original, p.name_en, p.brand,
                        p.category, p.available, p.pack_qty, p.pack_unit, p.regular_price, p.promo_price,
                        p.promo_until, p.match_status, p.match_confidence, i.id, false, now(), now()
                    FROM jsonb_to_recordset(?::jsonb) AS p(code text, name_original text, name_en text,
                        brand text, category text, available boolean, pack_qty numeric, pack_unit text,
                        regular_price numeric, promo_price numeric, promo_until date, match_status text,
                        match_confidence numeric, ingredient text)
                    JOIN store s ON s.code = p.code AND s.enabled
                    LEFT JOIN ingredient i ON i.code = p.ingredient
                    WHERE p.ingredient IS NULL OR i.id IS NOT NULL
                    """, batch));
        if (System.getenv("SMARTMEAL_RECIPE_SNAPSHOT") != null) {
            load("SMARTMEAL_RECIPE_SNAPSHOT", batch -> jdbc.update("""
                    WITH source AS (
                        SELECT * FROM jsonb_to_recordset(?::jsonb) AS data(id uuid, lines jsonb)
                    ), lines AS (
                        INSERT INTO recipe_ingredient (recipe_id, position, ingredient_id, name, original_text,
                                                      grams_per_portion, to_taste)
                        SELECT s.id, l.pos, i.id, '', '', (l.item ->> 1)::numeric, (l.item ->> 2)::boolean
                        FROM source s CROSS JOIN LATERAL jsonb_array_elements(s.lines) WITH ORDINALITY AS l(item, pos)
                        LEFT JOIN ingredient i ON i.code = (l.item ->> 0)
                    )
                    INSERT INTO recipe (id, code, servings, source, source_url, source_locale, status, created_at, updated_at)
                    SELECT id, id::text, 1, 'EDA_RU', 'test/' || id, 'ru', 'ACTIVE', now(), now() FROM source
                    """, batch));
        }
        jdbc.execute("CREATE TEMP TABLE baseline ON COMMIT DROP AS SELECT id, match_status, ingredient_id FROM store_product");
        Set<UUID> before = report("before");
        List<String> stores = jdbc.queryForList("""
                SELECT DISTINCT s.code FROM store s JOIN store_product p ON p.store_id = s.id ORDER BY 1
                """, String.class);
        for (String code : stores) {
            System.out.println(code + " " + enrichment.rematch(code));
        }
        Set<UUID> after = report("after");
        if (!before.isEmpty() || !after.isEmpty()) {
            long kept = before.stream().filter(after::contains).count();
            System.out.printf("costs gained=%d lost=%d%n", after.size() - kept, before.size() - kept);
        }
        jdbc.query("""
                SELECT lower(trim(coalesce(name_en, name_original))) AS label,
                       count(DISTINCT store_id) AS shops, count(*) AS cards, min(category) AS example
                FROM store_product
                WHERE match_status = 'PENDING' AND ingredient_id IS NULL AND available
                GROUP BY 1 HAVING count(DISTINCT store_id) >= 2
                ORDER BY shops DESC, cards DESC, label LIMIT 100
                """, (RowCallbackHandler) rs -> System.out.printf("REVIEW %d | %d | %s | %s%n",
                        rs.getInt("shops"), rs.getInt("cards"), rs.getString("label"), rs.getString("example")));
        jdbc.query("""
                SELECT DISTINCT s.code, i.code, p.name_original, p.category FROM store_product p
                JOIN baseline b ON p.id = b.id JOIN ingredient i ON i.id = p.ingredient_id
                JOIN store s ON s.id = p.store_id
                WHERE p.match_status = 'AUTO' AND (b.match_status <> 'AUTO' OR b.ingredient_id IS DISTINCT FROM p.ingredient_id)
                ORDER BY 1, 2, 3
                """, (RowCallbackHandler) rs ->
                System.out.printf("AUTO %s | %s | %s | %s%n", rs.getString(1), rs.getString(2),
                        rs.getString(3), rs.getString(4) == null ? "" : rs.getString(4).strip()));
        for (String code : stores) {
            assertThat(enrichment.rematch(code).changed()).as("repeat %s", code).isZero();
        }
    }

    private static void load(String variable, ToIntFunction<String> insert) throws Exception {
        int count = 0;
        try (var input = Files.newBufferedReader(Path.of(System.getenv(variable)))) {
            while (true) {
                List<String> lines = input.lines().limit(1000).toList();
                if (lines.isEmpty()) {
                    break;
                }
                int inserted = insert.applyAsInt("[" + String.join(",", lines) + "]");
                assertThat(inserted).as("Check snapshot codes in %s", variable).isEqualTo(lines.size());
                count += inserted;
            }
        }
        assertThat(count).isPositive();
    }

    private Set<UUID> report(String stage) {
        Set<UUID> costed = Set.of();
        if (System.getenv("SMARTMEAL_RECIPE_SNAPSHOT") != null) {
            PriceRecalculationService.Result prices = recalculation.recalculate();
            List<UUID> ids = recipes.plannableRecipeIds();
            costed = cache.find(ids).orElseThrow().keySet();
            assertThat(costed).hasSize(prices.recipesCosted());
            System.out.printf("%s recipes=%d %s fullScore=%d%n", stage, ids.size(), prices,
                    jdbc.queryForObject("SELECT count(*) FROM recipe WHERE availability_score = 1", Integer.class));
        }
        System.out.printf("%s %s%n", stage, jdbc.queryForMap("""
                SELECT count(*) AS products, count(*) FILTER (WHERE match_status = 'AUTO') AS auto,
                       count(*) FILTER (WHERE match_status = 'PENDING') AS pending,
                       count(DISTINCT coalesce(name_en, name_original)) FILTER (WHERE match_status = 'PENDING') AS names,
                       count(*) FILTER (WHERE match_status = 'PENDING' AND ingredient_id IS NULL) AS no_suggestion
                FROM store_product
                """));
        Map<UUID, String> codes = jdbc.query("SELECT id, code FROM ingredient", (rs, i) ->
                Map.entry(rs.getObject(1, UUID.class), rs.getString(2))).stream()
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        StoreOffers current = offers.find(codes.keySet(), AppLocale.EN);
        reportCart(stage, codes, current);
        List<StoreOffer> available = current.offers();
        System.out.printf("%s in-stock=%d ingredients=%d%n", stage, available.size(),
                available.stream().map(StoreOffer::ingredientId).distinct().count());
        List<StoreOffer> usable = available.stream()
                .filter(o -> o.price().signum() > 0 && o.packGrams() != null && o.packGrams().signum() > 0).toList();
        Map<UUID, Set<UUID>> byStore = usable.stream().collect(Collectors.groupingBy(StoreOffer::storeId,
                Collectors.mapping(StoreOffer::ingredientId, Collectors.toSet())));
        Map<String, Long> coverage = byStore.values().stream().flatMap(Set::stream).map(codes::get)
                .collect(Collectors.groupingBy(c -> c, Collectors.counting()));
        System.out.printf("%s usable=%d ingredients=%d stores=%s%n", stage, usable.size(), coverage.size(),
                new java.util.TreeMap<>(coverage));
        if (System.getenv("SMARTMEAL_RECIPE_SNAPSHOT") != null) {
            reportMissingPrices(stage, coverage.keySet());
        }
        jdbc.query("""
                SELECT s.id, s.code, count(*) FILTER (WHERE p.match_status = 'AUTO')
                FROM store_product p JOIN store s ON p.store_id = s.id GROUP BY s.id ORDER BY s.code
                """, (RowCallbackHandler) rs ->
                System.out.printf("%s %s AUTO=%d ingredients=%d%n", stage, rs.getString(2),
                        rs.getInt(3), byStore.getOrDefault(rs.getObject(1, UUID.class), Set.of()).size()));
        // IDs differ between the test containers and the original stores. Compare all inputs and decisions
        // per store without exposing any IDs, and keep repeated labels in the comparison.
        jdbc.query("""
                WITH decisions AS (
                    SELECT s.code, json_build_array(p.name_original, p.name_en, p.brand, p.category,
                               p.available, p.pack_qty, p.pack_unit, p.regular_price, p.promo_price, p.promo_until,
                               p.match_status, p.match_confidence, i.code)::text AS line
                    FROM store_product p JOIN store s ON p.store_id = s.id
                    LEFT JOIN ingredient i ON i.id = p.ingredient_id
                    WHERE s.enabled AND NOT p.is_deleted AND p.match_status IN ('AUTO','PENDING','CONFIRMED','REJECTED')
                )
                SELECT code, encode(sha256(convert_to(string_agg(line, chr(10) ORDER BY line COLLATE "C"), 'UTF8')), 'hex')
                FROM decisions GROUP BY code ORDER BY code COLLATE "C"
                """, (RowCallbackHandler) rs -> System.out.printf("%s snapshot %s %s%n", stage,
                        rs.getString(1), rs.getString(2)));
        return costed;
    }

    /** Same four ingredients that were missing in the original cart, with fixed test weights. */
    private static void reportCart(String stage, Map<UUID, String> codes, StoreOffers offers) {
        Map<String, Integer> grams = Map.of("chicken", 1500, "chicken_wing", 600, "beef", 500, "beef_liver", 600);
        List<PurchaseItem> items = codes.entrySet().stream().filter(e -> grams.containsKey(e.getValue()))
                .sorted(Map.Entry.comparingByValue())
                .map(e -> new PurchaseItem(e.getKey(), e.getKey(), e.getValue(), BigDecimal.valueOf(grams.get(e.getValue()))))
                .toList();
        assertThat(items).hasSize(grams.size());
        for (int limit = 1; limit <= 2; limit++) {
            CartPlan plan = CartOptimizer.optimize(items, offers, limit, new BigDecimal("3.00"));
            System.out.printf("%s cart maxStores=%d missing=%s limited=%s%n", stage, limit,
                    plan.missing().stream().map(PurchaseItem::name).toList(), plan.searchLimited());
            if (!plan.options().isEmpty()) {
                var best = plan.options().getFirst();
                System.out.printf("%s cart total=%s stores=%s%n", stage, best.total(),
                        best.stores().stream().map(s -> s.store().code()).toList());
                best.stores().forEach(store -> store.lines().forEach(line -> {
                    assertThat(line.offer().ingredientId()).isEqualTo(line.item().ingredientId());
                    assertThat(line.offer().packGrams().multiply(BigDecimal.valueOf(line.packs())))
                            .isGreaterThanOrEqualTo(line.item().grams());
                    System.out.printf("%s cart %s | %s | %s | %d x %s g | %s%n", stage, store.store().code(),
                            line.item().name(), line.offer().name(), line.packs(), line.offer().packGrams(), line.cost());
                }));
            }
        }
    }

    /** A recipe gains a portion cost if the only missing price becomes available. */
    private void reportMissingPrices(String stage, Set<String> pricedCodes) {
        jdbc.query("""
                WITH missing AS (
                    SELECT ri.recipe_id, min(i.code) AS code
                    FROM recipe_ingredient ri LEFT JOIN ingredient i ON ri.ingredient_id = i.id
                    WHERE NOT ri.to_taste AND NOT coalesce(i.is_staple, false)
                      AND (i.code IS NULL OR ri.grams_per_portion IS NULL OR NOT (i.code = ANY (?)))
                    GROUP BY ri.recipe_id
                    HAVING bool_and(i.code IS NOT NULL AND ri.grams_per_portion IS NOT NULL)
                       AND count(DISTINCT i.code) = 1
                )
                SELECT code, count(*) FROM missing GROUP BY code ORDER BY count(*) DESC, code LIMIT 25
                """, ps -> ps.setArray(1, ps.getConnection().createArrayOf("text", pricedCodes.toArray())),
                (RowCallbackHandler) rs -> System.out.printf("%s one-missing %s recipes=%d%n",
                        stage, rs.getString(1), rs.getInt(2)));
    }
}
