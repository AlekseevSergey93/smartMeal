package org.smart.meal.pricing.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.smart.meal.TestUsers;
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

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ProductMatchControllerTest {

    private static final String MATCHES = "/api/v1/admin/pricing/matches";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbc;

    private TestStores stores;
    private TestStores.Store store;
    private String token;
    private UUID beetroot;
    private UUID kefir;
    private UUID napkins;

    @BeforeEach
    void setUp() throws Exception {
        stores = new TestStores(jdbc);
        store = stores.store();
        beetroot = stores.product(store, "Halvatzis Steamed Beetroot 500g").nameEn("Halvatzis Steamed Beetroot 500g")
                .category("Vegetables / FRESH VEGETABLES").pack("500", "G").price("2.39").promo("1.89").match("beetroot", "PENDING", "0.5").insert();
        kefir = stores.product(store, "Alambra Kefir 500ml").nameEn("Alambra Kefir 500ml")
                .match("feta", "PENDING", "0.3").insert();
        napkins = stores.product(store, "Fay Napkins x100").match(null, "PENDING", null).insert();
        token = new TestUsers(mockMvc, objectMapper).adminToken();
    }

    @AfterEach
    void tearDown() {
        stores.deleteTestStores();
    }

    @Test
    void listsPendingMatchesWithSuggestionsFirst() throws Exception {
        JsonNode page = json(perform(get(MATCHES).param("status", "PENDING").param("size", "200"))
                .andExpect(status().isOk()));

        List<String> ours = new ArrayList<>();
        for (JsonNode item : page.get("content")) {
            if (store.code().equals(item.get("storeCode").asText())) {
                ours.add(item.get("id").asText());
            }
        }
        assertThat(ours).containsExactly(beetroot.toString(), kefir.toString(), napkins.toString());

        JsonNode first = item(page, beetroot);
        assertThat(first.get("ingredientCode").asText()).isEqualTo("beetroot");
        assertThat(first.get("ingredientName").asText()).isEqualTo("Beetroot");
        assertThat(first.get("effectivePrice").decimalValue()).isEqualByComparingTo("1.89");
        assertThat(first.get("packUnit").asText()).isEqualTo("G");
        assertThat(first.get("category").asText()).isEqualTo("Vegetables / FRESH VEGETABLES");
        assertThat(item(page, napkins).get("ingredientCode").isNull()).isTrue();
    }

    @Test
    void retiredStoresStayOutOfModeration() throws Exception {
        var retired = stores.store("en", "OFFLINE", false);
        var id = stores.product(retired, "Retired product").match(null, "PENDING", null).insert();
        JsonNode page = json(perform(get(MATCHES).param("size", "200")).andExpect(status().isOk()));
        assertThat(page.get("content").findValuesAsText("id")).contains(beetroot.toString()).doesNotContain(id.toString());
    }

    @Test
    void ingredientNamesFollowTheRequestLanguage() throws Exception {
        JsonNode page = json(perform(get(MATCHES).param("size", "200").header(HttpHeaders.ACCEPT_LANGUAGE, "ru"))
                .andExpect(status().isOk()));

        assertThat(item(page, beetroot).get("ingredientName").asText()).isEqualTo("Свекла");
    }

    @Test
    void confirmsTheSuggestedIngredient() throws Exception {
        JsonNode view = json(perform(put(MATCHES + "/" + beetroot).content("""
                {"status": "CONFIRMED"}""")).andExpect(status().isOk()));

        assertThat(view.get("status").asText()).isEqualTo("CONFIRMED");
        assertThat(view.get("ingredientCode").asText()).isEqualTo("beetroot");
        assertThat(view.get("confidence").decimalValue()).isEqualByComparingTo("1");
    }

    @Test
    void confirmsAnotherIngredient() throws Exception {
        JsonNode view = json(perform(put(MATCHES + "/" + kefir).content("""
                {"status": "CONFIRMED", "ingredientCode": "milk"}""")).andExpect(status().isOk()));

        assertThat(view.get("ingredientCode").asText()).isEqualTo("milk");
        assertThat(jdbc.queryForObject("""
                SELECT i.code FROM store_product p JOIN ingredient i ON i.id = p.ingredient_id WHERE p.id = ?""",
                String.class, kefir)).isEqualTo("milk");
    }

    @Test
    void rejectsAMatch() throws Exception {
        JsonNode view = json(perform(put(MATCHES + "/" + kefir).content("""
                {"status": "REJECTED"}""")).andExpect(status().isOk()));

        assertThat(view.get("status").asText()).isEqualTo("REJECTED");
        assertThat(view.get("ingredientCode").isNull()).isTrue();
        assertThat(view.get("confidence").isNull()).isTrue();
    }

    @Test
    void invalidDecisionsAreRejected() throws Exception {
        perform(put(MATCHES + "/" + kefir).content("""
                {"status": "CONFIRMED", "ingredientCode": "no_such_ingredient"}"""))
                .andExpect(status().isUnprocessableEntity());
        perform(put(MATCHES + "/" + napkins).content("""
                {"status": "CONFIRMED"}""")).andExpect(status().isUnprocessableEntity());
        perform(put(MATCHES + "/" + kefir).content("""
                {"status": "AUTO", "ingredientCode": "milk"}""")).andExpect(status().isUnprocessableEntity());
        perform(put(MATCHES + "/" + kefir).content("{}")).andExpect(status().isBadRequest());
        perform(put(MATCHES + "/" + UUID.randomUUID()).content("""
                {"status": "REJECTED"}""")).andExpect(status().isNotFound());
    }

    @Test
    void requiresAuthentication() throws Exception {
        mockMvc.perform(get(MATCHES)).andExpect(status().isUnauthorized());
    }

    @Test
    void ordinaryUsersCannotModerate() throws Exception {
        String user = new TestUsers(mockMvc, objectMapper).userToken();

        mockMvc.perform(get(MATCHES).header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(status().isForbidden());
        mockMvc.perform(put(MATCHES + "/" + kefir).header(HttpHeaders.AUTHORIZATION, "Bearer " + user)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"status": "REJECTED"}"""))
                .andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT match_status FROM store_product WHERE id = ?", String.class, kefir))
                .isEqualTo("PENDING");
    }

    // ------------------------------------------------------------------------------------------------

    private ResultActions perform(MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON));
    }

    private JsonNode json(ResultActions result) throws Exception {
        return objectMapper.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private static JsonNode item(JsonNode page, UUID id) {
        for (JsonNode item : page.get("content")) {
            if (item.get("id").asText().equals(id.toString())) {
                return item;
            }
        }
        throw new AssertionError("Product " + id + " is not in the page");
    }
}
