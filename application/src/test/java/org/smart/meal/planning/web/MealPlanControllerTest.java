package org.smart.meal.planning.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.smart.meal.TestRecipes;
import org.smart.meal.TestcontainersConfiguration;
import org.smart.meal.planning.MealPlanSelected;
import org.smart.meal.pricing.cost.RecipeCostCache;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@RecordApplicationEvents
@Import(TestcontainersConfiguration.class)
class MealPlanControllerTest {

    /** Recipes of this test use their own cuisine, so recipes inserted by other tests do not interfere. */
    private static final String CUISINE = "MEDITERRANEAN";
    private static final String TARGET = """
            {"kcal": 2000, "protein": 120, "fat": 67, "carbs": 230}""";
    private static final LocalDate START = LocalDate.of(2027, 1, 4);
    /** Redis hash of portion costs (docs/domain/pricing.md); deleted after a test fills it. */
    private static final String COST_CACHE_KEY = "smartmeal:pricing:recipe-portion-cost";

    private static boolean catalogCreated;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ApplicationEvents events;

    @Autowired
    private RecipeCostCache costCache;

    @Autowired
    private StringRedisTemplate redis;

    private String token;

    @BeforeEach
    void setUp() throws Exception {
        createCatalog();
        token = registerAndLogin();
    }

    // --- generation -----------------------------------------------------------------------------

    @Test
    void generatesThreeVariantsPerDayWithinTolerances() throws Exception {
        JsonNode plan = generate(7, START, TARGET, 3);

        assertThat(plan.get("status").asText()).isEqualTo("DRAFT");
        assertThat(plan.get("startDate").asText()).isEqualTo(START.toString());
        assertThat(plan.get("slots")).extracting(s -> s.get("slot").asText())
                .containsExactly("BREAKFAST", "LUNCH", "DINNER");
        assertThat(plan.get("dayPlans")).hasSize(7);
        for (JsonNode day : plan.get("dayPlans")) {
            JsonNode variants = day.get("variants");
            assertThat(variants).hasSize(3);
            assertThat(variants.get(0).get("selected").asBoolean()).isTrue();
            assertThat(variants.get(1).get("selected").asBoolean()).isFalse();
            assertThat(variants.get(0).get("withinTolerance").asBoolean()).isTrue();
            for (JsonNode variant : variants) {
                assertThat(variant.get("meals")).hasSize(3);
                assertThat(variant.get("estCostEur").isNull()).as("prices are unknown before pricing").isTrue();
                for (JsonNode meal : variant.get("meals")) {
                    assertThat(meal.get("recipe").get("title").asText()).startsWith("Test ");
                    assertThat(meal.get("recipe").get("cuisine").get("code").asText()).isEqualTo(CUISINE);
                }
            }
        }
        assertThat(plan.get("selectedCostEur").isNull()).isTrue();
    }

    /**
     * Prices are known (the cost cache of pricing is filled): a quarter of the recipes is far too expensive for
     * the budget, the rest is cheap. The selected days avoid expensive recipes; costs of meals, days and the plan
     * are consistent; alternatives carry their cost.
     */
    @Test
    void appliesBudgetWhenPricesAreKnown() throws Exception {
        List<UUID> catalog = jdbc.queryForList("SELECT id FROM recipe WHERE cuisine_code = ? ORDER BY id",
                UUID.class, CUISINE);
        Map<UUID, BigDecimal> portionCosts = new HashMap<>();
        for (int i = 0; i < catalog.size(); i++) {
            portionCosts.put(catalog.get(i), new BigDecimal(i % 4 == 0 ? "20.00" : "1.50"));
        }
        costCache.replaceAll(portionCosts);
        try {
            JsonNode plan = json(perform(post("/api/v1/meal-plans"), """
                    {"days": 3, "startDate": "%s", "mealsPerDay": 3, "target": %s, "budgetEur": 24.00,
                     "cuisines": ["%s"]}""".formatted(START, TARGET, CUISINE))
                    .andExpect(status().isCreated()));

            BigDecimal selected = BigDecimal.ZERO;
            for (JsonNode day : plan.get("dayPlans")) {
                for (JsonNode variant : day.get("variants")) {
                    BigDecimal sum = BigDecimal.ZERO;
                    for (JsonNode meal : variant.get("meals")) {
                        BigDecimal cost = meal.get("costEur").decimalValue();
                        BigDecimal multiplier = meal.get("portionMultiplier").decimalValue();
                        UUID recipeId = UUID.fromString(meal.get("recipe").get("id").asText());
                        assertThat(cost).isEqualByComparingTo(portionCosts.get(recipeId).multiply(multiplier)
                                .setScale(2, RoundingMode.HALF_UP));
                        sum = sum.add(cost);
                    }
                    assertThat(variant.get("estCostEur").decimalValue()).isCloseTo(sum, within(new BigDecimal("0.02")));
                }
                JsonNode best = day.get("variants").get(0);
                assertThat(best.get("meals")).as("day %d", day.get("dayNo").asInt())
                        .allSatisfy(meal -> assertThat(meal.get("costEur").decimalValue()).isLessThan(BigDecimal.TEN));
                selected = selected.add(best.get("estCostEur").decimalValue());
            }
            assertThat(plan.get("budgetEur").decimalValue()).isEqualByComparingTo("24.00");
            assertThat(plan.get("selectedCostEur").decimalValue()).isEqualByComparingTo(selected);
            assertThat(plan.get("remainingBudgetEur").decimalValue())
                    .isEqualByComparingTo(new BigDecimal("24.00").subtract(selected));

            String mealUrl = "/api/v1/meal-plans/" + plan.get("id").asText() + "/days/1/variants/1/meals/2";
            JsonNode alternatives = json(perform(get(mealUrl + "/alternatives?limit=5"), null)
                    .andExpect(status().isOk()));
            assertThat(alternatives).isNotEmpty()
                    .allSatisfy(a -> assertThat(a.get("costEur").isNull()).isFalse());
        } finally {
            redis.delete(COST_CACHE_KEY);
        }
    }

    /** NFR-06: generation of 7 days (including loading the candidates and saving the plan) ≤ 2 s. */
    @Test
    void sevenDayGenerationTakesLessThanTwoSeconds() throws Exception {
        generate(7, START, TARGET, 4); // warm-up

        long started = System.nanoTime();
        generate(7, START, TARGET, 4);
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(2));
    }

    @Test
    void usesDailyTargetAndPreferencesOfTheProfile() throws Exception {
        perform(post("/api/v1/meal-plans"), """
                {"days": 1, "cuisines": ["%s"]}""".formatted(CUISINE))
                .andExpect(status().isBadRequest());

        perform(put("/api/v1/me/daily-target"), """
                {"kcal": 1800, "protein": 110, "fat": 60, "carbs": 205}""")
                .andExpect(status().isOk());
        perform(put("/api/v1/me/preferences"), """
                {"cuisines": ["%s"], "mealsPerDay": 4, "maxStores": 2, "visitPenaltyEur": 3}""".formatted(CUISINE))
                .andExpect(status().isOk());

        JsonNode plan = json(perform(post("/api/v1/meal-plans"), """
                {"days": 1}""").andExpect(status().isCreated()));

        assertThat(plan.get("target").get("kcal").asInt()).isEqualTo(1800);
        assertThat(plan.get("mealsPerDay").asInt()).isEqualTo(4);
        assertThat(plan.get("cuisines")).extracting(JsonNode::asText).containsExactly(CUISINE);
        assertThat(plan.get("startDate").asText()).isEqualTo(LocalDate.now().toString());
    }

    @Test
    void respectsAllergiesExcludedIngredientsAndCategories() throws Exception {
        perform(put("/api/v1/me/allergies"), """
                {"allergens": ["EGGS"]}""").andExpect(status().isOk());
        perform(put("/api/v1/me/excluded-ingredient-categories"), """
                {"categories": ["MEAT"]}""").andExpect(status().isOk());
        perform(put("/api/v1/me/excluded-ingredients"), """
                {"ingredientCodes": ["rice"]}""").andExpect(status().isOk());

        JsonNode plan = generate(7, START, TARGET, 3);

        Set<UUID> planned = recipeIds(plan);
        assertThat(planned).isNotEmpty();
        for (UUID recipeId : planned) {
            Integer violations = jdbc.queryForObject("""
                    SELECT (SELECT count(*) FROM recipe_allergen WHERE recipe_id = ? AND allergen = 'EGGS')
                         + (SELECT count(*) FROM recipe_ingredient ri JOIN ingredient i ON i.id = ri.ingredient_id
                            WHERE ri.recipe_id = ? AND (i.category = 'MEAT' OR i.code = 'rice'))
                         + (SELECT count(*) FROM recipe WHERE id = ? AND availability_score IS DISTINCT FROM 1)
                    """, Integer.class, recipeId, recipeId, recipeId);
            assertThat(violations).as("recipe %s", recipeId).isZero();
        }
    }

    @Test
    void rejectsInvalidParameters() throws Exception {
        perform(post("/api/v1/meal-plans"), """
                {"days": 2, "target": %s}""".formatted(TARGET)).andExpect(status().isBadRequest());
        perform(post("/api/v1/meal-plans"), """
                {"days": 1, "mealsPerDay": 7, "target": %s}""".formatted(TARGET)).andExpect(status().isBadRequest());
        perform(post("/api/v1/meal-plans"), """
                {"days": 1, "target": {"kcal": 100, "protein": 1, "fat": 1, "carbs": 1}}""")
                .andExpect(status().isBadRequest());
        // nothing left: other tests have no recipes of this cuisine without ingredients
        perform(put("/api/v1/me/excluded-ingredient-categories"), """
                {"categories": ["MEAT", "FISH", "DAIRY", "VEGETABLE", "FRUIT", "GRAIN", "SPICE", "OIL", "OTHER"]}""")
                .andExpect(status().isOk());
        perform(post("/api/v1/meal-plans"), """
                {"days": 1, "cuisines": ["JAPANESE"], "target": %s}""".formatted(TARGET))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void requiresAuthentication() throws Exception {
        mockMvc.perform(get("/api/v1/meal-plans")).andExpect(status().isUnauthorized());
    }

    // --- variants, replacement, manual mode -----------------------------------------------------

    @Test
    void selectsAnotherVariant() throws Exception {
        String planId = generate(3, START, TARGET, 3).get("id").asText();

        JsonNode plan = json(perform(put("/api/v1/meal-plans/" + planId + "/days/2/selected-variant"), """
                {"variantNo": 3}""").andExpect(status().isOk()));

        JsonNode variants = plan.get("dayPlans").get(1).get("variants");
        assertThat(variants).extracting(v -> v.get("selected").asBoolean()).containsExactly(false, false, true);
        assertThat(plan.get("dayPlans").get(0).get("variants").get(0).get("selected").asBoolean()).isTrue();

        perform(put("/api/v1/meal-plans/" + planId + "/days/2/selected-variant"), """
                {"variantNo": 4}""").andExpect(status().isNotFound());
    }

    @Test
    void replacesMealWithCloseAlternative() throws Exception {
        JsonNode plan = generate(1, START, TARGET, 3);
        String planId = plan.get("id").asText();
        JsonNode variant = plan.get("dayPlans").get(0).get("variants").get(0);
        JsonNode lunch = variant.get("meals").get(1);
        Set<String> inVariant = new HashSet<>();
        variant.get("meals").forEach(m -> inVariant.add(m.get("recipe").get("id").asText()));

        String mealUrl = "/api/v1/meal-plans/" + planId + "/days/1/variants/1/meals/2";
        JsonNode alternatives = json(perform(get(mealUrl + "/alternatives?limit=5"), null)
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.VARY, HttpHeaders.ACCEPT_LANGUAGE)));

        assertThat(alternatives).hasSize(5);
        assertThat(alternatives).extracting(a -> a.get("distance").decimalValue()).isSorted();
        double lunchKcal = lunch.get("nutrition").get("kcal").asDouble();
        for (JsonNode alternative : alternatives) {
            assertThat(inVariant).doesNotContain(alternative.get("recipe").get("id").asText());
            assertThat(alternative.get("recipe").get("category").get("code").asText()).isIn("SOUP", "MAIN", "SALAD");
            assertThat(Math.abs(alternative.get("nutrition").get("kcal").asDouble() - lunchKcal) / lunchKcal)
                    .isLessThanOrEqualTo(0.25);
        }

        String replacement = alternatives.get(0).get("recipe").get("id").asText();
        JsonNode updated = json(perform(put(mealUrl), """
                {"recipeId": "%s"}""".formatted(replacement)).andExpect(status().isOk()));

        assertThat(updated.get("meals").get(1).get("recipe").get("id").asText()).isEqualTo(replacement);
        assertThat(updated.get("meals").get(1).get("portionMultiplier").decimalValue())
                .isEqualByComparingTo(alternatives.get(0).get("portionMultiplier").decimalValue());
        double sum = 0;
        for (JsonNode meal : updated.get("meals")) {
            sum += meal.get("nutrition").get("kcal").asDouble();
        }
        assertThat(updated.get("totals").get("kcal").asDouble()).isCloseTo(sum, org.assertj.core.data.Offset.offset(0.5));
        assertThat(updated.get("remaining").get("kcal").asDouble())
                .isCloseTo(2000 - updated.get("totals").get("kcal").asDouble(), org.assertj.core.data.Offset.offset(0.1));
    }

    @Test
    void rejectsRecipeNotAllowedForSlotOrUser() throws Exception {
        perform(put("/api/v1/me/allergies"), """
                {"allergens": ["EGGS"]}""").andExpect(status().isOk());
        String planId = generate(1, START, TARGET, 3).get("id").asText();
        String breakfastUrl = "/api/v1/meal-plans/" + planId + "/days/1/variants/1/meals/1";

        UUID dessert = new TestRecipes(jdbc).recipe("DESSERT", 600).cuisine(CUISINE).availability("1").insert();
        perform(put(breakfastUrl), """
                {"recipeId": "%s"}""".formatted(dessert)).andExpect(status().isBadRequest());

        UUID eggBreakfast = new TestRecipes(jdbc).recipe("BREAKFAST", 600).cuisine(CUISINE)
                .availability("1").ingredients("egg").allergens("EGGS").insert();
        perform(put(breakfastUrl), """
                {"recipeId": "%s"}""".formatted(eggBreakfast)).andExpect(status().isBadRequest());

        UUID partial = new TestRecipes(jdbc).recipe("BREAKFAST", 600).cuisine(CUISINE).availability("0.999").insert();
        UUID unknown = new TestRecipes(jdbc).recipe("BREAKFAST", 600).cuisine(CUISINE).insert();
        JsonNode options = json(perform(get(breakfastUrl + "/alternatives"), null).andExpect(status().isOk()));
        for (UUID missing : List.of(partial, unknown)) {
            assertThat(options).extracting(a -> a.get("recipe").get("id").asText()).doesNotContain(missing.toString());
            perform(put(breakfastUrl), """
                    {"recipeId": "%s"}""".formatted(missing)).andExpect(status().isBadRequest());
        }

        UUID breakfast = new TestRecipes(jdbc).recipe("BREAKFAST", 600).cuisine(CUISINE).availability("1").insert();
        perform(put(breakfastUrl), """
                {"recipeId": "%s", "portionMultiplier": 2.5}""".formatted(breakfast)).andExpect(status().isBadRequest());
        perform(put(breakfastUrl), """
                {"recipeId": "%s", "portionMultiplier": 1.25}""".formatted(breakfast))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meals[0].portionMultiplier").value(1.25))
                .andExpect(jsonPath("$.meals[0].nutrition.kcal").value(750.0));
    }

    @Test
    void assemblesDayManuallyAndConfirms() throws Exception {
        String planId = generate(1, START, TARGET, 3).get("id").asText();
        String dayUrl = "/api/v1/meal-plans/" + planId + "/days/1";

        // confirm requires every meal of the selected variant
        JsonNode manual = json(perform(post(dayUrl + "/variants"), null).andExpect(status().isCreated()));
        assertThat(manual.get("variantNo").asInt()).isEqualTo(4);
        assertThat(manual.get("manual").asBoolean()).isTrue();
        assertThat(manual.get("selected").asBoolean()).isTrue();
        assertThat(manual.get("meals")).isEmpty();
        assertThat(manual.get("remaining").get("kcal").asDouble()).isEqualTo(2000.0);
        perform(post("/api/v1/meal-plans/" + planId + "/confirm"), null).andExpect(status().isConflict());

        for (int mealNo = 1; mealNo <= 3; mealNo++) {
            String mealUrl = dayUrl + "/variants/4/meals/" + mealNo;
            JsonNode alternatives = json(perform(get(mealUrl + "/alternatives"), null).andExpect(status().isOk()));
            assertThat(alternatives).isNotEmpty();
            manual = json(perform(put(mealUrl), """
                    {"recipeId": "%s"}""".formatted(alternatives.get(0).get("recipe").get("id").asText()))
                    .andExpect(status().isOk()));
        }
        assertThat(manual.get("meals")).hasSize(3);
        assertThat(manual.get("remaining").get("kcal").asDouble()).isLessThan(2000.0);

        // remove and re-add a meal
        perform(delete(dayUrl + "/variants/4/meals/3"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meals.length()").value(2));
        String dinner = json(perform(get(dayUrl + "/variants/4/meals/3/alternatives"), null)).get(0)
                .get("recipe").get("id").asText();
        perform(put(dayUrl + "/variants/4/meals/3"), """
                {"recipeId": "%s"}""".formatted(dinner)).andExpect(status().isOk());

        JsonNode confirmed = json(perform(post("/api/v1/meal-plans/" + planId + "/confirm"), null)
                .andExpect(status().isOk()));
        assertThat(confirmed.get("status").asText()).isEqualTo("CONFIRMED");
        assertThat(confirmed.get("confirmedAt").isNull()).isFalse();

        List<MealPlanSelected> published = events.stream(MealPlanSelected.class).toList();
        assertThat(published).hasSize(1);
        MealPlanSelected event = published.getFirst();
        assertThat(event.planId()).isEqualTo(UUID.fromString(planId));
        assertThat(event.meals()).hasSize(3);
        assertThat(event.meals()).allSatisfy(m -> assertThat(m.date()).isEqualTo(START));
        assertThat(event.meals().get(2).recipeId()).isEqualTo(UUID.fromString(dinner));

        // a confirmed plan cannot be changed
        perform(put(dayUrl + "/selected-variant"), """
                {"variantNo": 1}""").andExpect(status().isConflict());
        perform(post("/api/v1/meal-plans/" + planId + "/confirm"), null).andExpect(status().isConflict());
    }

    @Test
    void doesNotRepeatRecipesOfConfirmedPlanWithinInterval() throws Exception {
        JsonNode first = generate(1, START, TARGET, 3);
        String firstId = first.get("id").asText();
        perform(post("/api/v1/meal-plans/" + firstId + "/confirm"), null).andExpect(status().isOk());
        Set<UUID> eaten = new HashSet<>();
        first.get("dayPlans").get(0).get("variants").get(0).get("meals")
                .forEach(m -> eaten.add(UUID.fromString(m.get("recipe").get("id").asText())));

        // next two days are within the 3-day interval
        JsonNode second = generate(3, START.plusDays(1), TARGET, 3);
        for (int day = 0; day < 2; day++) {
            for (JsonNode variant : second.get("dayPlans").get(day).get("variants")) {
                for (JsonNode meal : variant.get("meals")) {
                    assertThat(eaten).doesNotContain(UUID.fromString(meal.get("recipe").get("id").asText()));
                }
            }
        }
    }

    @Test
    void plansOfOtherUsersAreNotVisible() throws Exception {
        String planId = generate(1, START, TARGET, 3).get("id").asText();
        perform(get("/api/v1/meal-plans"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(planId));

        token = registerAndLogin();
        perform(get("/api/v1/meal-plans/" + planId), null).andExpect(status().isNotFound());
        perform(get("/api/v1/meal-plans"), null).andExpect(jsonPath("$.length()").value(0));
    }

    // --- helpers --------------------------------------------------------------------------------

    /**
     * 25 recipes per category with kcal and macro shares around a balanced diet; a third contains
     * chicken (MEAT), a quarter eggs (allergen EGGS), some rice; a few are hardly available in Limassol.
     */
    private void createCatalog() {
        synchronized (MealPlanControllerTest.class) {
            if (catalogCreated) {
                return;
            }
            TestRecipes recipes = new TestRecipes(jdbc);
            SplittableRandom random = new SplittableRandom(2026);
            String[][] categories = {{"BREAKFAST", "450", "750"}, {"SOUP", "500", "900"}, {"MAIN", "450", "950"},
                    {"SALAD", "300", "700"}, {"SNACK", "150", "350"}, {"DESSERT", "150", "400"}};
            for (String[] category : categories) {
                double min = Double.parseDouble(category[1]);
                double max = Double.parseDouble(category[2]);
                for (int i = 0; i < 25; i++) {
                    List<String> ingredients = new ArrayList<>();
                    List<String> allergens = new ArrayList<>();
                    if (i % 3 == 0) {
                        ingredients.add("chicken_breast");
                    }
                    if (i % 4 == 1) {
                        ingredients.add("egg");
                        allergens.add("EGGS");
                    }
                    if (i % 5 == 2) {
                        ingredients.add("rice");
                    }
                    TestRecipes.Builder builder = recipes.recipe(category[0], min + random.nextDouble() * (max - min))
                            .cuisine(CUISINE)
                            .shares(0.18 + random.nextDouble() * 0.14, 0.24 + random.nextDouble() * 0.12)
                            .ingredients(ingredients.toArray(String[]::new))
                            .allergens(allergens.toArray(String[]::new));
                    builder.availability(i == 24 ? "0.9" : "1").insert();
                }
            }
            catalogCreated = true;
        }
    }

    private JsonNode generate(int days, LocalDate start, String target, int mealsPerDay) throws Exception {
        return json(perform(post("/api/v1/meal-plans"), """
                {"days": %d, "startDate": "%s", "mealsPerDay": %d, "target": %s, "cuisines": ["%s"]}
                """.formatted(days, start, mealsPerDay, target, CUISINE))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.VARY, HttpHeaders.ACCEPT_LANGUAGE)));
    }

    private static Set<UUID> recipeIds(JsonNode plan) {
        Set<UUID> ids = new HashSet<>();
        plan.get("dayPlans").forEach(day -> day.get("variants").forEach(variant -> variant.get("meals")
                .forEach(meal -> ids.add(UUID.fromString(meal.get("recipe").get("id").asText())))));
        return ids;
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
        String email = "planner-" + UUID.randomUUID() + "@example.com";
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
