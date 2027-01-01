package org.smart.meal.optimization.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.smart.meal.TestRecipes;
import org.smart.meal.TestcontainersConfiguration;
import org.smart.meal.pricing.TestStores;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Confirmed plan → shopping list → cart options over test stores: an offline store (visit penalty) with cheap
 * eggs and an online store (delivery) with cheap chicken.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class CartOptionControllerTest {

    /** Recipes of this test use their own cuisine, so recipes inserted by other tests do not interfere. */
    private static final String CUISINE = "MEXICAN";
    private static final LocalDate START = LocalDate.of(2027, 4, 1);
    private static final Duration LIST_BUILT = Duration.ofSeconds(10);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbc;

    private TestStores stores;
    private String token;
    private TestStores.Store market;
    private TestStores.Store online;
    private String listId;

    @BeforeEach
    void setUp() throws Exception {
        stores = new TestStores(jdbc);
        stores.deleteTestStores();
        TestRecipes recipes = new TestRecipes(jdbc);
        UUID omelet = recipes.recipe("BREAKFAST", 600).cuisine(CUISINE).availability("1").insert();
        line(omelet, 0, "egg", "яйца", "100");
        line(omelet, 1, null, "соус понзу", "30");
        UUID stew = recipes.recipe("MAIN", 700).cuisine(CUISINE).availability("1").insert();
        line(stew, 0, "chicken_breast", "куриное филе", "250");
        UUID salad = recipes.recipe("MAIN", 650).cuisine(CUISINE).availability("1").insert();
        line(salad, 0, "chicken_breast", "куриная грудка", "250");
        token = registerAndLogin();
        listId = awaitListId(confirmDay(omelet, stew, salad));

        market = stores.store("en", "OFFLINE", true);
        stores.product(market, "Chicken Fillet 1kg").pack("1000", "G").price("8.00")
                .match("chicken_breast", "CONFIRMED", "1").insert();
        stores.product(market, "Eggs 6 pcs").pack("6", "PCS").price("0.50")
                .match("egg", "AUTO", "0.95").insert();

        online = stores.store("en", "ONLINE", true);
        jdbc.update("UPDATE store SET delivery_fee = 2.50, free_delivery_from = 50.00 WHERE id = ?", online.id());
        UUID chicken = stores.product(online, "Chicken Breast 500g").pack("500", "G").price("4.00").promo("3.00")
                .match("chicken_breast", "AUTO", "0.9").insert();
        jdbc.update("UPDATE store_product SET url = ? WHERE id = ?", "https://shop.example/chicken", chicken);
        jdbc.update("INSERT INTO store_product_i18n (store_product_id, locale, name) VALUES (?, 'ru', ?)",
                chicken, "Куриная грудка 500 г");
        stores.product(online, "Eggs 10 pcs").pack("10", "PCS").price("4.00").match("egg", "AUTO", "0.95").insert();
        // not usable: deleted, pending moderation, disabled store
        stores.product(online, "Chicken (gone)").pack("500", "G").price("0.10")
                .match("chicken_breast", "AUTO", "0.9").deleted().insert();
        stores.product(online, "Chicken (pending)").pack("500", "G").price("0.10")
                .match("chicken_breast", "PENDING", "0.5").insert();
        TestStores.Store disabled = stores.store("en", "OFFLINE", false);
        stores.product(disabled, "Chicken (disabled store)").pack("500", "G").price("0.10")
                .match("chicken_breast", "AUTO", "0.9").insert();
    }

    @AfterEach
    void tearDown() {
        stores.deleteTestStores();
    }

    @Test
    void offersCartOptionsWithProductsAndLinks() throws Exception {
        long started = System.nanoTime();
        JsonNode cart = json(perform(get(url()), null)
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.VARY, HttpHeaders.ACCEPT_LANGUAGE)));
        long millis = (System.nanoTime() - started) / 1_000_000;
        assertThat(millis).as("NFR-06: cart optimization ≤ 1 s").isLessThan(1000);

        assertThat(cart.get("shoppingListId").asText()).isEqualTo(listId);
        assertThat(cart.get("maxStores").asInt()).isEqualTo(2);
        assertThat(cart.required("searchLimited").asBoolean()).isFalse();
        // the unmatched line is sold nowhere
        assertThat(cart.get("missing")).extracting(m -> m.get("name").asText()).containsExactly("соус понзу");

        assertThat(cart.at("/missing/0/reason").asText()).isEqualTo("UNMATCHED");
        assertThat(cart.at("/missing/0/grams").decimalValue()).isEqualByComparingTo("30");
        assertThat(cart.get("comparison")).isEmpty();

        // both: chicken online 3.00 (promo) + delivery 2.50, eggs in the market 0.50 + visit 3.00 = 9.00;
        // online only: 3.00 + 4.00 + 2.50 = 9.50; market only: 8.00 + 0.50 + 3.00 = 11.50
        JsonNode options = cart.get("options");
        assertThat(options).extracting(o -> money(o.get("total")),
                        o -> money(o.get("savings")), o -> o.get("stores").size())
                .containsExactly(tuple("9.00", "0.50", 2), tuple("9.50", "0.00", 1));

        JsonNode best = options.get(0);
        assertThat(best.get("goods").decimalValue()).isEqualByComparingTo("3.50");
        assertThat(best.get("storeCosts").decimalValue()).isEqualByComparingTo("5.50");
        JsonNode marketCart = storeCart(best, market);
        assertThat(marketCart.get("online").asBoolean()).isFalse();
        assertThat(marketCart.get("storeCost").decimalValue()).isEqualByComparingTo("3.00");
        assertThat(marketCart.get("lines")).extracting(l -> l.get("productName").asText(), l -> l.get("packs").asInt())
                .containsExactly(tuple("Eggs 6 pcs", 1));
        assertThat(marketCart.get("lines").get(0).get("url").isNull()).isTrue();

        JsonNode onlineCart = storeCart(best, online);
        assertThat(onlineCart.get("online").asBoolean()).isTrue();
        assertThat(onlineCart.get("storeCost").decimalValue()).isEqualByComparingTo("2.50");
        JsonNode chicken = onlineCart.get("lines").get(0);
        assertThat(chicken.get("itemName").asText()).isEqualTo("Chicken breast");
        assertThat(chicken.get("productName").asText()).isEqualTo("Chicken Breast 500g");
        assertThat(chicken.get("grams").decimalValue()).isEqualByComparingTo("500");
        assertThat(chicken.get("packGrams").decimalValue()).isEqualByComparingTo("500");
        assertThat(chicken.get("packs").asInt()).isEqualTo(1);
        assertThat(chicken.get("packPrice").decimalValue()).as("promotion applies").isEqualByComparingTo("3.00");
        assertThat(chicken.get("cost").decimalValue()).isEqualByComparingTo("3.00");
        assertThat(chicken.get("url").asText()).isEqualTo("https://shop.example/chicken");

        // product names follow Accept-Language
        JsonNode ru = json(perform(get(url()).header(HttpHeaders.ACCEPT_LANGUAGE, "ru"), null)
                .andExpect(status().isOk()));
        JsonNode ruChicken = storeCart(ru.get("options").get(0), online).get("lines").get(0);
        assertThat(ruChicken.get("productName").asText()).isEqualTo("Куриная грудка 500 г");
        assertThat(ruChicken.get("itemName").asText()).isEqualTo("Куриное филе");
    }

    @Test
    void returnsIndividualMissingReasonsAndASeparateSameItemsComparison() throws Exception {
        jdbc.update("DELETE FROM store_product WHERE store_id = ? AND name_original = 'Eggs 10 pcs'", online.id());
        jdbc.update("DELETE FROM store_product WHERE store_id = ? AND name_original = 'Chicken Fillet 1kg'", market.id());

        JsonNode cart = json(perform(get(url()), null).andExpect(status().isOk()));
        assertThat(cart.get("options")).hasSize(2);
        assertThat(cart.at("/options/0/savings").isNull()).isTrue();
        assertThat(cart.at("/options/0/missing")).isEqualTo(cart.get("missing"));
        assertThat(cart.at("/options/1/missing")).hasSize(2);
        assertThat(cart.at("/options/1/missing")).anySatisfy(item -> {
            assertThat(item.get("reason").asText()).isEqualTo("OTHER_STORES");
            assertThat(item.get("stores").get(0).asText()).isEqualTo("Test store " + online.code());
        });
        assertThat(cart.get("comparison")).hasSize(1);
        assertThat(cart.at("/comparison/0/total").decimalValue()).isEqualByComparingTo("3.50");
    }

    @Test
    void followsUserPreferencesAndExcludedPositions() throws Exception {
        perform(put("/api/v1/me/preferences"), """
                {"cuisines": [], "mealsPerDay": 3, "maxStores": 2, "visitPenaltyEur": 10.00}""")
                .andExpect(status().isOk());

        // an expensive visit: online only 9.50 wins; both (3.00 + 2.50 + 0.50 + 10.00 = 16.00) is not offered,
        // market only: 8.50 + 10.00 = 18.50
        JsonNode options = json(perform(get(url()), null).andExpect(status().isOk())).get("options");
        assertThat(options).extracting(o -> money(o.get("total")),
                        o -> o.get("stores").get(0).get("storeCode").asText())
                .containsExactly(tuple("9.50", online.code()));

        perform(put("/api/v1/me/preferences"), """
                {"cuisines": [], "mealsPerDay": 3, "maxStores": 1, "visitPenaltyEur": 0.00}""")
                .andExpect(status().isOk());
        // free visits, but one store only: market 8.50 < online 9.50
        options = json(perform(get(url()), null).andExpect(status().isOk())).get("options");
        assertThat(options).extracting(o -> money(o.get("total")))
                .containsExactly("8.50");

        // excluded positions are not bought: eggs only
        JsonNode list = json(perform(get("/api/v1/shopping-lists/" + listId), null));
        for (JsonNode item : list.get("items")) {
            if ("chicken_breast".equals(item.get("ingredientCode").asText())) {
                perform(patch("/api/v1/shopping-lists/" + listId + "/items/" + item.get("id").asText()), """
                        {"include": false}""").andExpect(status().isOk());
            }
        }
        JsonNode cart = json(perform(get(url()), null).andExpect(status().isOk()));
        assertThat(cart.get("options").get(0).get("total").decimalValue()).isEqualByComparingTo("0.50");
        assertThat(cart.get("options").get(0).get("stores").get(0).get("lines"))
                .extracting(l -> l.get("productName").asText()).containsExactly("Eggs 6 pcs");
    }

    @Test
    void ordinaryGroceriesUseTheSameChoiceAndRecalculateFeesForAllPacks() throws Exception {
        UUID alternative = stores.product(online, "Chicken 300g").pack("300", "G").price("2.50")
                .match("chicken_breast", "CONFIRMED", "1").insert();
        UUID item = jdbc.queryForObject("""
                SELECT si.id FROM shopping_item si JOIN ingredient i ON si.ingredient_id=i.id
                WHERE si.list_id=? AND i.code='chicken_breast'""", UUID.class, UUID.fromString(listId));
        String path = "/api/v1/shopping-lists/" + listId + "/items/" + item + "/product";
        JsonNode original = json(perform(get(url()), null));
        assertThat(cartLine(original, item).get("alternatives")).hasSize(2);
        jdbc.update("UPDATE store SET free_delivery_from=5 WHERE id=?", online.id());
        JsonNode changed = json(perform(put(path), product(alternative)).andExpect(status().isOk()));
        assertThat(cartLine(changed, item).get("packs").intValue()).isEqualTo(2);
        assertThat(cartLine(changed, item).get("cost").decimalValue()).isEqualByComparingTo("5");
        assertThat(storeCart(changed.at("/options/0"), online).get("storeCost").decimalValue()).isZero();
        assertThat(cartLine(json(perform(get(url()), null)), item).get("productId").asText())
                .isEqualTo(alternative.toString());
    }

    @Test
    void choosesWineForTheWholeListAndRepricesAgainstCurrentStock() throws Exception {
        UUID item = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO shopping_item (id, list_id, ingredient_id, name, total_grams, amount_incomplete, is_staple, include)
                SELECT ?, ?, id, 'Dry white wine', 148.50, false, false, true FROM ingredient WHERE code='wine_white_dry'
                """, item, UUID.fromString(listId));
        UUID economy = bottle("Economy", "750", "3.99");
        UUID standard = bottle("Standard", "750", "6.00");
        UUID premium = bottle("Premium", "750", "9.00");
        bottle("Too cheap", "750", "2.99");
        UUID mini = bottle("Mini", "187", "1.19");
        UUID other = stores.product(online, "Red").pack("750", "ML").price("6.00")
                .match("wine_red_dry", "AUTO", "1").insert();
        String path = "/api/v1/shopping-lists/" + listId + "/items/" + item + "/product";
        JsonNode cart = json(perform(get(url()), null).andExpect(status().isOk()));
        JsonNode line = cartLine(cart, item);
        assertThat(line.get("alternatives")).hasSize(4);
        assertThat(line.get("productId").asText()).isEqualTo(standard.toString());
        assertThat(line.get("neededMl").decimalValue()).isEqualByComparingTo("150");
        assertThat(line.get("usedCost").decimalValue()).isEqualByComparingTo("1.20");
        assertThat(line.get("remainingMl").decimalValue()).isEqualByComparingTo("600");

        perform(put(path), product(other)).andExpect(status().isConflict());
        JsonNode changed = json(perform(put(path), product(mini)).andExpect(status().isOk()));
        assertThat(cartLine(changed, item).get("productId").asText()).isEqualTo(mini.toString());
        assertThat(changed.at("/options/0/total").decimalValue())
                .isEqualByComparingTo(cart.at("/options/0/total").decimalValue().subtract(new BigDecimal("4.81")));
        assertThat(cartLine(changed, item).get("remainingMl").decimalValue()).isEqualByComparingTo("37");
        perform(put("/api/v1/me/preferences"), """
                {"cuisines":[],"mealsPerDay":3,"maxStores":2,"visitPenaltyEur":3,"wineTier":"PREMIUM"}""")
                .andExpect(status().isOk());
        jdbc.update("UPDATE store_product SET regular_price=1.79 WHERE id=?", mini);
        jdbc.update("UPDATE shopping_item SET total_grams=297 WHERE id=?", item);
        JsonNode persisted = cartLine(json(perform(get(url()), null)), item);
        assertThat(persisted.get("productId").asText()).isEqualTo(mini.toString());
        assertThat(persisted.get("packs").intValue()).isEqualTo(2);
        assertThat(persisted.get("cost").decimalValue()).isEqualByComparingTo("3.58");
        jdbc.update("UPDATE store_product SET available=false WHERE id=?", mini);
        JsonNode fallback = json(perform(get(url()), null));
        assertThat(fallback.at("/selections/0/available").booleanValue()).isFalse();
        assertThat(cartLine(fallback, item).get("productId").asText()).isEqualTo(premium.toString());
        perform(put(path), product(mini)).andExpect(status().isConflict());
        perform(put(path), product(economy)).andExpect(status().isOk());
        JsonNode reset = json(perform(put(path), "{\"productId\":null}").andExpect(status().isOk()));
        assertThat(reset.get("selections")).isEmpty();
        assertThat(cartLine(reset, item).get("productId").asText()).isEqualTo(premium.toString());
        token = registerAndLogin();
        perform(put(path), product(economy)).andExpect(status().isNotFound());
    }

    private UUID bottle(String name, String volume, String price) {
        return stores.product(online, name).pack(volume, "ML").price(price).match("wine_white_dry", "AUTO", "1").insert();
    }

    private static String product(UUID id) {
        return "{\"productId\":\"" + id + "\"}";
    }

    private static JsonNode cartLine(JsonNode cart, UUID id) {
        for (JsonNode store : cart.at("/options/0/stores")) {
            for (JsonNode line : store.get("lines")) {
                if (line.get("shoppingItemId").asText().equals(id.toString())) return line;
            }
        }
        throw new AssertionError("Item missing: " + id);
    }

    @Test
    void listsOfOtherUsersAreNotVisible() throws Exception {
        mockMvc.perform(get(url())).andExpect(status().isUnauthorized());
        perform(get("/api/v1/shopping-lists/" + UUID.randomUUID() + "/cart-options"), null)
                .andExpect(status().isNotFound());
        token = registerAndLogin();
        perform(get(url()), null).andExpect(status().isNotFound());
    }

    // ------------------------------------------------------------------------------------------------

    /** Amounts in EUR with cents: the test mapper reads JSON numbers as doubles (9.00 → 9.0). */
    private static String money(JsonNode amount) {
        return amount.decimalValue().setScale(2, RoundingMode.UNNECESSARY).toPlainString();
    }

    private static JsonNode storeCart(JsonNode option, TestStores.Store store) {
        for (JsonNode cart : option.get("stores")) {
            if (cart.get("storeCode").asText().equals(store.code())) {
                return cart;
            }
        }
        throw new AssertionError("No cart of store " + store.code() + " in " + option);
    }

    private String url() {
        return "/api/v1/shopping-lists/" + listId + "/cart-options";
    }

    /** One-day plan assembled manually from the given recipes, one portion each. */
    private String confirmDay(UUID... recipes) throws Exception {
        JsonNode plan = json(perform(post("/api/v1/meal-plans"), """
                {"days": 1, "startDate": "%s", "mealsPerDay": 3, "cuisines": ["%s"],
                 "target": {"kcal": 2000, "protein": 120, "fat": 67, "carbs": 230}}
                """.formatted(START, CUISINE)).andExpect(status().isCreated()));
        String planId = plan.get("id").asText();
        String dayUrl = "/api/v1/meal-plans/" + planId + "/days/1";
        int variantNo = json(perform(post(dayUrl + "/variants"), null).andExpect(status().isCreated()))
                .get("variantNo").asInt();
        for (int mealNo = 1; mealNo <= recipes.length; mealNo++) {
            perform(put(dayUrl + "/variants/" + variantNo + "/meals/" + mealNo), """
                    {"recipeId": "%s", "portionMultiplier": 1.0}""".formatted(recipes[mealNo - 1]))
                    .andExpect(status().isOk());
        }
        perform(post("/api/v1/meal-plans/" + planId + "/confirm"), null).andExpect(status().isOk());
        return planId;
    }

    /** The list is built asynchronously after the confirming transaction commits. */
    private String awaitListId(String planId) {
        return await().atMost(LIST_BUILT).until(() -> {
            JsonNode lists = json(perform(get("/api/v1/shopping-lists").param("mealPlanId", planId), null)
                    .andExpect(status().isOk()));
            return lists.isEmpty() ? null : lists.get(0).get("id").asText();
        }, id -> id != null);
    }

    private void line(UUID recipe, int position, String code, String name, String grams) {
        jdbc.update("""
                        INSERT INTO recipe_ingredient (recipe_id, position, ingredient_id, name, grams_per_portion,
                                                       to_taste, original_text)
                        VALUES (?, ?, (SELECT id FROM ingredient WHERE code = ?), ?, ?, ?, ?)
                        """, recipe, position, code, name, grams == null ? null : new BigDecimal(grams),
                grams == null, name);
    }

    private ResultActions perform(MockHttpServletRequestBuilder request, String body) throws Exception {
        request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token).contentType(MediaType.APPLICATION_JSON);
        if (body != null) {
            request.content(body);
        }
        return mockMvc.perform(request);
    }

    private JsonNode json(ResultActions result) throws Exception {
        return objectMapper.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private String registerAndLogin() throws Exception {
        String email = "cart-" + UUID.randomUUID() + "@example.com";
        String credentials = """
                {"email": "%s", "password": "secret-password"}""".formatted(email);
        mockMvc.perform(post("/api/v1/users").contentType(MediaType.APPLICATION_JSON).content(credentials))
                .andExpect(status().isCreated());
        String body = mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(credentials))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("accessToken").asText();
    }
}
