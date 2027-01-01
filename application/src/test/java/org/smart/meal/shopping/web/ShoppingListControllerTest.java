package org.smart.meal.shopping.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.smart.meal.TestRecipes;
import org.smart.meal.TestcontainersConfiguration;
import org.smart.meal.planning.MealPlanSelected;
import org.smart.meal.shopping.ShoppingListService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Confirmation of a meal plan → {@code MealPlanSelected} → asynchronous listener → shopping list → REST.
 * The day is assembled manually from recipes with known ingredient lines, so the totals are exact.
 */
@SpringBootTest
@AutoConfigureMockMvc
@RecordApplicationEvents
@Import(TestcontainersConfiguration.class)
class ShoppingListControllerTest {

    /** Recipes of this test use their own cuisine, so recipes inserted by other tests do not interfere. */
    private static final String CUISINE = "JAPANESE";
    private static final LocalDate START = LocalDate.of(2027, 3, 1);
    private static final Duration LIST_BUILT = Duration.ofSeconds(10);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ApplicationEvents events;

    @Autowired
    private ShoppingListService shoppingLists;

    private String token;
    private UUID omelet;
    private UUID chickenStew;
    private UUID chickenSalad;

    @BeforeEach
    void setUp() throws Exception {
        TestRecipes recipes = new TestRecipes(jdbc);
        omelet = recipes.recipe("BREAKFAST", 600).cuisine(CUISINE).availability("1").insert();
        line(omelet, 0, "egg", "яйца", "100");
        line(omelet, 1, "salt", "соль", "2");
        line(omelet, 2, null, "Соус  Понзу", null); // not matched, "to taste"
        chickenStew = recipes.recipe("MAIN", 700).cuisine(CUISINE).availability("1").insert();
        line(chickenStew, 0, "chicken_breast", "куриное филе", "250");
        line(chickenStew, 1, "olive_oil", "оливковое масло", "15");
        line(chickenStew, 2, null, "соус понзу", "30");
        chickenSalad = recipes.recipe("MAIN", 650).cuisine(CUISINE).availability("1").insert();
        line(chickenSalad, 0, "chicken_breast", "куриная грудка", "200");
        token = registerAndLogin();
    }

    @Test
    void buildsListFromConfirmedPlanAndTogglesItems() throws Exception {
        String planId = confirmDay("1.0", "1.5", "1.0");

        String listId = awaitListId(planId);
        JsonNode list = json(perform(get("/api/v1/shopping-lists/" + listId), null)
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.VARY, HttpHeaders.ACCEPT_LANGUAGE)));

        assertThat(list.get("mealPlanId").asText()).isEqualTo(planId);
        assertThat(list.get("startDate").asText()).isEqualTo(START.toString());
        assertThat(list.get("days").asInt()).isEqualTo(1);

        // items by store section (category), the unmatched line last
        JsonNode items = list.get("items");
        assertThat(items).extracting(i -> i.get("name").asText())
                .containsExactly("Chicken breast", "Egg", "Соус  Понзу");
        assertItem(items.get(0), "chicken_breast", "580", "G", "575.0", false, true); // 250 × 1.5 + 200
        assertThat(items.get(0).get("category").asText()).isEqualTo("MEAT");
        assertItem(items.get(1), "egg", "2", "PCS", "100.0", false, true);              // 100 g / 50 g
        assertItem(items.get(2), null, "45", "G", "45.0", true, true);                  // 30 × 1.5 + to taste
        assertThat(items.get(2).get("category").isNull()).isTrue();

        // staples: «проверьте дома», not included by default
        JsonNode staples = list.get("staples");
        assertThat(staples).extracting(i -> i.get("ingredientCode").asText()).containsExactly("salt", "olive_oil");
        assertItem(staples.get(0), "salt", "2", "G", "2.0", false, false);
        assertItem(staples.get(1), "olive_oil", "25", "ML", "22.5", false, false);     // 15 × 1.5 g / 0.91
        assertThat(staples).allMatch(i -> i.get("staple").asBoolean());

        // include a staple, exclude a regular item
        String saltId = staples.get(0).get("id").asText();
        String chickenId = items.get(0).get("id").asText();
        perform(patch("/api/v1/shopping-lists/" + listId + "/items/" + saltId), """
                {"include": true}""").andExpect(status().isOk());
        list = json(perform(patch("/api/v1/shopping-lists/" + listId + "/items/" + chickenId), """
                {"include": false}""").andExpect(status().isOk()));
        assertThat(list.get("items").get(0).get("include").asBoolean()).isFalse();
        assertThat(list.get("staples").get(0).get("include").asBoolean()).isTrue();

        // names follow Accept-Language
        JsonNode ru = json(perform(get("/api/v1/shopping-lists/" + listId).header(HttpHeaders.ACCEPT_LANGUAGE, "ru"),
                null).andExpect(status().isOk()));
        assertThat(ru.get("items").get(0).get("name").asText()).isEqualTo("Куриное филе");

        // the publication is completed once the list is saved (event publication registry)
        await().atMost(LIST_BUILT).untilAsserted(() -> assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM event_publication
                WHERE completion_date IS NULL AND serialized_event LIKE ?""", Integer.class, "%" + planId + "%"))
                .isZero());
    }

    @Test
    void repeatedDeliveryOfTheEventKeepsTheList() throws Exception {
        String planId = confirmDay("1.0", "1.0", "1.0");
        String listId = awaitListId(planId);
        JsonNode egg = json(perform(get("/api/v1/shopping-lists/" + listId), null)).get("items").get(1);
        perform(patch("/api/v1/shopping-lists/" + listId + "/items/" + egg.get("id").asText()), """
                {"include": false}""").andExpect(status().isOk());

        MealPlanSelected event = events.stream(MealPlanSelected.class)
                .filter(e -> e.planId().toString().equals(planId)).findFirst().orElseThrow();
        shoppingLists.build(event); // at-least-once delivery: the event comes again

        JsonNode lists = json(perform(get("/api/v1/shopping-lists").param("mealPlanId", planId), null));
        assertThat(lists).hasSize(1);
        JsonNode list = json(perform(get("/api/v1/shopping-lists/" + listId), null));
        assertThat(list.get("items").get(1).get("ingredientCode").asText()).isEqualTo("egg");
        assertThat(list.get("items").get(1).get("include").asBoolean()).as("user changes are kept").isFalse();
    }

    @Test
    void listsOfOtherUsersAreNotVisible() throws Exception {
        String planId = confirmDay("1.0", "1.0", "1.0");
        String listId = awaitListId(planId);
        String itemId = json(perform(get("/api/v1/shopping-lists/" + listId), null))
                .get("items").get(0).get("id").asText();

        perform(patch("/api/v1/shopping-lists/" + listId + "/items/" + UUID.randomUUID()), """
                {"include": true}""").andExpect(status().isNotFound());
        perform(patch("/api/v1/shopping-lists/" + listId + "/items/" + itemId), "{}")
                .andExpect(status().isBadRequest());

        token = registerAndLogin();
        perform(get("/api/v1/shopping-lists/" + listId), null).andExpect(status().isNotFound());
        perform(patch("/api/v1/shopping-lists/" + listId + "/items/" + itemId), """
                {"include": false}""").andExpect(status().isNotFound());
        assertThat(json(perform(get("/api/v1/shopping-lists"), null))).isEmpty();
        mockMvc.perform(get("/api/v1/shopping-lists")).andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------------------------------------------

    /** One-day plan assembled manually: omelet, chicken stew, chicken salad with the given multipliers. */
    private String confirmDay(String breakfast, String lunch, String dinner) throws Exception {
        JsonNode plan = json(perform(post("/api/v1/meal-plans"), """
                {"days": 1, "startDate": "%s", "mealsPerDay": 3, "cuisines": ["%s"],
                 "target": {"kcal": 2000, "protein": 120, "fat": 67, "carbs": 230}}
                """.formatted(START, CUISINE)).andExpect(status().isCreated()));
        String planId = plan.get("id").asText();
        String dayUrl = "/api/v1/meal-plans/" + planId + "/days/1";
        int variantNo = json(perform(post(dayUrl + "/variants"), null).andExpect(status().isCreated()))
                .get("variantNo").asInt();
        UUID[] recipes = {omelet, chickenStew, chickenSalad};
        String[] multipliers = {breakfast, lunch, dinner};
        for (int mealNo = 1; mealNo <= 3; mealNo++) {
            perform(put(dayUrl + "/variants/" + variantNo + "/meals/" + mealNo), """
                    {"recipeId": "%s", "portionMultiplier": %s}""".formatted(recipes[mealNo - 1], multipliers[mealNo - 1]))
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

    private static void assertItem(JsonNode item, String code, String quantity, String unit, String grams,
                                   boolean incomplete, boolean include) {
        if (code == null) {
            assertThat(item.get("ingredientCode").isNull()).isTrue();
        } else {
            assertThat(item.get("ingredientCode").asText()).isEqualTo(code);
        }
        assertThat(item.get("quantity").decimalValue()).isEqualByComparingTo(quantity);
        assertThat(item.get("unit").asText()).isEqualTo(unit);
        assertThat(item.get("grams").decimalValue()).isEqualByComparingTo(grams);
        assertThat(item.get("amountIncomplete").asBoolean()).isEqualTo(incomplete);
        assertThat(item.get("include").asBoolean()).isEqualTo(include);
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
        String email = "shopper-" + UUID.randomUUID() + "@example.com";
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
