package org.smart.meal.catalog.web;

import org.junit.jupiter.api.Test;
import org.smart.meal.TestcontainersConfiguration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.smart.meal.catalog.domain.IngredientRepository;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.lessThan;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Search over the seeded ingredient dictionary (V3 migration); the endpoint is public. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class IngredientSearchTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TransactionTemplate transaction;

    @Test
    void findsByAliasWithNameInRequestedLocale() throws Exception {
        mockMvc.perform(get("/api/v1/ingredients").param("q", "грудк").header(HttpHeaders.ACCEPT_LANGUAGE, "ru"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.VARY, HttpHeaders.ACCEPT_LANGUAGE))
                .andExpect(jsonPath("$.content[?(@.code == 'chicken_breast')].name").value("Куриное филе"));
    }

    @Test
    void findsByNameCaseInsensitively() throws Exception {
        mockMvc.perform(get("/api/v1/ingredients").param("q", "GARLIC"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].code", hasItem("garlic")))
                .andExpect(jsonPath("$.content[?(@.code == 'garlic')].name").value("Garlic"))
                .andExpect(jsonPath("$.content[0].id").isNotEmpty());
    }

    @Test
    void treatsLikeWildcardsLiterally() throws Exception {
        mockMvc.perform(get("/api/v1/ingredients").param("q", "chicken_b"))
                .andExpect(jsonPath("$.content[*].code", hasItem("chicken_breast")));
        // only aliases with a literal % ("2% milk", "сливки 20%"...), not the whole dictionary
        mockMvc.perform(get("/api/v1/ingredients").param("q", "%"))
                .andExpect(jsonPath("$.content[*].code", hasItem("milk")))
                .andExpect(jsonPath("$.totalElements", lessThan(10)));
    }

    @Test
    void returnsAllIngredientsPagedWithoutQuery() throws Exception {
        mockMvc.perform(get("/api/v1/ingredients").param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(10)))
                .andExpect(jsonPath("$.totalElements", greaterThan(100)));
        mockMvc.perform(get("/api/v1/ingredients").param("size", "1000"))
                .andExpect(status().isBadRequest());
    }

    /**
     * The seeded dictionary is small, so the planner prefers seq scans; with them disabled the plan shows
     * whether every branch of the search query can use its trigram index at all. Plain index scans are disabled
     * too (a GIN trigram index is only read by bitmap scans): otherwise the planner may prefer a full scan of a
     * primary key, already ordered by ingredient id, e.g. while rows of a later migration are still in the GIN
     * pending list.
     */
    @Test
    void searchQueryUsesTrigramIndexes() {
        String sql = "EXPLAIN " + IngredientRepository.SEARCH_SQL.replace(":pattern", "'%чесн%'");
        String plan = transaction.execute(status -> {
            jdbc.execute("SET LOCAL enable_seqscan = off");
            jdbc.execute("SET LOCAL enable_indexscan = off");
            return String.join("\n", jdbc.queryForList(sql, String.class));
        });

        assertThat(plan).contains("idx_ingredient_code_trgm", "idx_ingredient_i18n_name_trgm", "idx_ingredient_alias_trgm");
    }

    @Test
    void referencesContainLocalizedIngredientCategories() throws Exception {
        mockMvc.perform(get("/api/v1/catalog/references").header(HttpHeaders.ACCEPT_LANGUAGE, "ru"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ingredientCategories", hasSize(10)))
                .andExpect(jsonPath("$.ingredientCategories[?(@.code == 'ALCOHOL')].name").value("Алкоголь"))
                .andExpect(jsonPath("$.ingredientCategories[?(@.code == 'FISH')].name").value("Рыба и морепродукты"));
    }
}
