package org.smart.meal.identity.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.smart.meal.TestcontainersConfiguration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.util.UUID;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class MeControllerTest {

    private static final String PASSWORD = "secret-password";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private String email;
    private String token;

    @BeforeEach
    void registerAndLogin() throws Exception {
        email = "user-" + UUID.randomUUID() + "@example.com";
        mockMvc.perform(post("/api/v1/users")
                        .header(HttpHeaders.ACCEPT_LANGUAGE, "ru")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "%s"}
                                """.formatted(email, PASSWORD)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.locale").value("ru"));
        token = login(email, PASSWORD);
    }

    // --- authentication -------------------------------------------------------------------------

    @Test
    void loginReturnsBearerToken() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(credentials(email, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresInSeconds").value(900)); // 15 min: renewed by the refresh token (ADR-8)
    }

    @Test
    void loginRejectsWrongPasswordAndUnknownEmail() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(credentials(email, "wrong-password")))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(credentials("nobody@example.com", PASSWORD)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void meRequiresValidToken() throws Exception {
        mockMvc.perform(get("/api/v1/me")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/me").header(HttpHeaders.AUTHORIZATION, "Bearer not-a-jwt"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(authorized(get("/api/v1/me")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.locale").value("ru"));
    }

    @Test
    void changesLocale() throws Exception {
        mockMvc.perform(authorized(put("/api/v1/me/locale")).content("""
                        {"locale": "en"}
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.locale").value("en"));
        mockMvc.perform(authorized(put("/api/v1/me/locale")).content("""
                        {"locale": "de"}
                        """))
                .andExpect(status().isBadRequest());
        // Greek is only a source language of store products
        mockMvc.perform(authorized(put("/api/v1/me/locale")).content("""
                        {"locale": "el"}
                        """))
                .andExpect(status().isBadRequest());
    }

    // --- profile and daily target ---------------------------------------------------------------

    @Test
    void savingProfileCalculatesDailyTargetAndRecordsWeight() throws Exception {
        mockMvc.perform(authorized(get("/api/v1/me/profile"))).andExpect(status().isNotFound());
        mockMvc.perform(authorized(get("/api/v1/me/daily-target"))).andExpect(status().isNotFound());

        mockMvc.perform(authorized(put("/api/v1/me/profile")).content(profile("80", "MAINTAIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ageYears").value(30))
                .andExpect(jsonPath("$.goal").value("MAINTAIN"));

        // male, 30 y, 180 cm, 80 kg, MODERATE: BMR 1780 × 1.55 = 2759 (see DailyTargetCalculatorTest)
        mockMvc.perform(authorized(get("/api/v1/me/daily-target")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.kcal").value(2759))
                .andExpect(jsonPath("$.protein").value(128.0))
                .andExpect(jsonPath("$.manual").value(false));

        // goal change recalculates the target
        mockMvc.perform(authorized(put("/api/v1/me/profile")).content(profile("80", "LOSE_WEIGHT")))
                .andExpect(status().isOk());
        mockMvc.perform(authorized(get("/api/v1/me/daily-target")))
                .andExpect(jsonPath("$.kcal").value(2345));

        mockMvc.perform(authorized(get("/api/v1/me/weight-history")))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].date").value(LocalDate.now().toString()))
                .andExpect(jsonPath("$[0].weightKg").value(80.0));
    }

    @Test
    void manualTargetIsKeptUntilReset() throws Exception {
        mockMvc.perform(authorized(put("/api/v1/me/profile")).content(profile("80", "MAINTAIN")))
                .andExpect(status().isOk());

        mockMvc.perform(authorized(put("/api/v1/me/daily-target")).content("""
                        {"kcal": 2000, "protein": 150, "fat": 60, "carbs": 210.5}
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.kcal").value(2000))
                .andExpect(jsonPath("$.manual").value(true));

        // weight change: manual target is not recalculated, the weight of the day is overwritten
        mockMvc.perform(authorized(put("/api/v1/me/profile")).content(profile("78.5", "MAINTAIN")))
                .andExpect(status().isOk());
        mockMvc.perform(authorized(get("/api/v1/me/daily-target")))
                .andExpect(jsonPath("$.kcal").value(2000))
                .andExpect(jsonPath("$.carbs").value(210.5))
                .andExpect(jsonPath("$.manual").value(true));
        mockMvc.perform(authorized(get("/api/v1/me/weight-history")))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].weightKg").value(78.5));

        mockMvc.perform(authorized(delete("/api/v1/me/daily-target/override")))
                .andExpect(status().isNoContent());
        // BMR 10·78.5 + 1125 − 150 + 5 = 1765 × 1.55 = 2735.75
        mockMvc.perform(authorized(get("/api/v1/me/daily-target")))
                .andExpect(jsonPath("$.kcal").value(2736))
                .andExpect(jsonPath("$.manual").value(false));
    }

    @Test
    void manualTargetWithoutProfileIsRemovedOnReset() throws Exception {
        mockMvc.perform(authorized(put("/api/v1/me/daily-target")).content("""
                        {"kcal": 1800, "protein": 120, "fat": 60, "carbs": 190}
                        """))
                .andExpect(status().isOk());

        mockMvc.perform(authorized(delete("/api/v1/me/daily-target/override")))
                .andExpect(status().isNoContent());
        mockMvc.perform(authorized(get("/api/v1/me/daily-target"))).andExpect(status().isNotFound());
    }

    @Test
    void rejectsInvalidProfileAndTarget() throws Exception {
        mockMvc.perform(authorized(put("/api/v1/me/profile")).content("""
                        {"sex": "MALE", "birthDate": "1990-01-01", "heightCm": 20, "weightKg": 80,
                         "activityLevel": "MODERATE", "goal": "MAINTAIN"}
                        """))
                .andExpect(status().isBadRequest());
        mockMvc.perform(authorized(put("/api/v1/me/profile")).content("""
                        {"sex": "MALE", "birthDate": "%s", "heightCm": 150, "weightKg": 40,
                         "activityLevel": "MODERATE", "goal": "MAINTAIN"}
                        """.formatted(LocalDate.now().minusYears(10))))
                .andExpect(status().isBadRequest());
        mockMvc.perform(authorized(put("/api/v1/me/daily-target")).content("""
                        {"kcal": 100, "protein": 10, "fat": 10, "carbs": 10}
                        """))
                .andExpect(status().isBadRequest());
    }

    // --- restrictions and preferences -----------------------------------------------------------

    @Test
    void replacesAllergies() throws Exception {
        mockMvc.perform(authorized(get("/api/v1/me/allergies")))
                .andExpect(jsonPath("$.allergens", hasSize(0)));

        mockMvc.perform(authorized(put("/api/v1/me/allergies")).content("""
                        {"allergens": ["NUTS", "LACTOSE"]}
                        """))
                .andExpect(status().isOk());
        mockMvc.perform(authorized(get("/api/v1/me/allergies")))
                .andExpect(jsonPath("$.allergens", containsInAnyOrder("NUTS", "LACTOSE")));

        mockMvc.perform(authorized(put("/api/v1/me/allergies")).content("""
                        {"allergens": ["UNKNOWN"]}
                        """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void replacesExcludedIngredientsByCode() throws Exception {
        mockMvc.perform(authorized(put("/api/v1/me/excluded-ingredients")).content("""
                        {"ingredientCodes": ["garlic", "chicken_breast"]}
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)));

        mockMvc.perform(authorized(get("/api/v1/me/excluded-ingredients")).header(HttpHeaders.ACCEPT_LANGUAGE, "ru"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].code").value("chicken_breast"))
                .andExpect(jsonPath("$[0].name").value("Куриное филе"))
                .andExpect(jsonPath("$[1].code").value("garlic"));

        // unknown code: 400 and nothing changes
        mockMvc.perform(authorized(put("/api/v1/me/excluded-ingredients")).content("""
                        {"ingredientCodes": ["garlic", "no_such_ingredient"]}
                        """))
                .andExpect(status().isBadRequest());
        mockMvc.perform(authorized(get("/api/v1/me/excluded-ingredients")))
                .andExpect(jsonPath("$", hasSize(2)));
    }

    @Test
    void replacesExcludedIngredientCategories() throws Exception {
        mockMvc.perform(authorized(get("/api/v1/me/excluded-ingredient-categories")))
                .andExpect(jsonPath("$.categories", hasSize(0)));

        mockMvc.perform(authorized(put("/api/v1/me/excluded-ingredient-categories")).content("""
                        {"categories": ["MEAT", "FISH"]}
                        """))
                .andExpect(status().isOk());
        mockMvc.perform(authorized(get("/api/v1/me/excluded-ingredient-categories")))
                .andExpect(jsonPath("$.categories", containsInAnyOrder("MEAT", "FISH")));

        mockMvc.perform(authorized(put("/api/v1/me/excluded-ingredient-categories")).content("""
                        {"categories": ["SWEETS"]}
                        """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void preferencesHaveDefaultsAndCanBeUpdated() throws Exception {
        mockMvc.perform(authorized(get("/api/v1/me/preferences")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cuisines", hasSize(0)))
                .andExpect(jsonPath("$.mealsPerDay").value(3))
                .andExpect(jsonPath("$.maxStores").value(2));

        mockMvc.perform(authorized(put("/api/v1/me/preferences")).content("""
                        {"cuisines": ["GREEK", "ITALIAN"], "mealsPerDay": 4, "maxStores": 3, "visitPenaltyEur": 2.5}
                        """))
                .andExpect(status().isOk());
        mockMvc.perform(authorized(get("/api/v1/me/preferences")))
                .andExpect(jsonPath("$.cuisines", containsInAnyOrder("GREEK", "ITALIAN")))
                .andExpect(jsonPath("$.mealsPerDay").value(4))
                .andExpect(jsonPath("$.visitPenaltyEur").value(2.5));

        mockMvc.perform(authorized(put("/api/v1/me/preferences")).content("""
                        {"cuisines": [], "mealsPerDay": 0, "maxStores": 3, "visitPenaltyEur": 2.5}
                        """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void purchaseStoreLimitIsOneThroughFive() throws Exception {
        String body = """
                {"cuisines": [], "mealsPerDay": 5, "maxStores": %d, "visitPenaltyEur": 3}
                """;
        for (int limit : new int[]{1, 5}) {
            mockMvc.perform(authorized(put("/api/v1/me/preferences")).content(body.formatted(limit)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.maxStores").value(limit));
        }
        for (int limit : new int[]{0, 6, 10}) {
            mockMvc.perform(authorized(put("/api/v1/me/preferences")).content(body.formatted(limit)))
                    .andExpect(status().isBadRequest());
        }
        mockMvc.perform(authorized(get("/api/v1/me/preferences")))
                .andExpect(jsonPath("$.maxStores").value(5));
    }

    // --- helpers --------------------------------------------------------------------------------

    private MockHttpServletRequestBuilder authorized(MockHttpServletRequestBuilder request) {
        return request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token).contentType(MediaType.APPLICATION_JSON);
    }

    private String login(String email, String password) throws Exception {
        String body = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(credentials(email, password)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode json = objectMapper.readTree(body);
        return json.get("accessToken").asText();
    }

    private static String credentials(String email, String password) {
        return """
                {"email": "%s", "password": "%s"}
                """.formatted(email, password);
    }

    /** Male, exactly 30 years old, 180 cm, MODERATE activity. */
    private static String profile(String weightKg, String goal) {
        return """
                {"sex": "MALE", "birthDate": "%s", "heightCm": 180, "weightKg": %s,
                 "activityLevel": "MODERATE", "goal": "%s"}
                """.formatted(LocalDate.now().minusYears(30), weightKg, goal);
    }
}
