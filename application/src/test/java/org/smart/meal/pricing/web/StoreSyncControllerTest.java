package org.smart.meal.pricing.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import net.javacrumbs.shedlock.core.LockConfiguration;
import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.core.SimpleLock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.smart.meal.TestUsers;
import org.smart.meal.TestcontainersConfiguration;
import org.smart.meal.pricing.TestStores;
import org.smart.meal.pricing.cost.PriceRecalculationService;
import org.smart.meal.pricing.matching.ProductEnrichmentService;
import org.smart.meal.pricing.scraper.ScrapedProduct;
import org.smart.meal.pricing.scraper.StoreScraper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Manual store sync by an administrator. Test stores with stub scrapers; enrichment and recalculation after
 * the sync are mocks (they would change data of other tests).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class StoreSyncControllerTest {

    private static final String MANUAL = "TEST_MANUAL";
    private static final String DISABLED = "TEST_DISABLED";

    @TestConfiguration(proxyBeanMethods = false)
    static class Scrapers {

        @Bean
        StoreScraper manualScraper() {
            return scraper(MANUAL);
        }

        @Bean
        StoreScraper disabledScraper() {
            return scraper(DISABLED);
        }

        private static StoreScraper scraper(String code) {
            return new StoreScraper() {
                @Override
                public String storeCode() {
                    return code;
                }

                @Override
                public List<ScrapedProduct> scrape() {
                    return List.of(
                            new ScrapedProduct("1", "Feta 400g", null, null, null, null, new BigDecimal("4.50"), null, null, null),
                            new ScrapedProduct("2", "Rice 1kg", null, null, null, null, new BigDecimal("1.80"), null, null, null));
                }
            };
        }
    }

    @MockitoBean
    private ProductEnrichmentService enrichment;

    @MockitoBean
    private PriceRecalculationService recalculation;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private LockProvider locks;

    private TestUsers users;

    @BeforeEach
    void setUp() {
        users = new TestUsers(mockMvc, objectMapper);
        jdbc.update("INSERT INTO store (id, code, name, type, locale, enabled) VALUES (gen_random_uuid(), ?, ?, 'OFFLINE', 'en', TRUE)",
                MANUAL, MANUAL);
        jdbc.update("INSERT INTO store (id, code, name, type, locale, enabled) VALUES (gen_random_uuid(), ?, ?, 'OFFLINE', 'en', FALSE)",
                DISABLED, DISABLED);
    }

    @AfterEach
    void tearDown() {
        new TestStores(jdbc).deleteTestStores();
    }

    @Test
    void administratorSynchronizesAStore() throws Exception {
        JsonNode result = json(sync(MANUAL, users.adminToken()).andExpect(status().isOk()));

        assertThat(result.get("storeCode").asText()).isEqualTo(MANUAL);
        assertThat(result.get("status").asText()).isEqualTo("SUCCESS");
        assertThat(result.get("itemsFound").asInt()).isEqualTo(2);
        assertThat(result.get("added").asInt()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT status FROM scrape_run WHERE id = ?::uuid", String.class,
                result.get("runId").asText())).isEqualTo("SUCCESS");

        // the lock is released at once: a second manual run is possible right away
        assertThat(json(sync(MANUAL, users.adminToken()).andExpect(status().isOk())).get("added").asInt()).isZero();
    }

    @Test
    void storeCodeIsCaseInsensitive() throws Exception {
        sync(MANUAL.toLowerCase(), users.adminToken()).andExpect(status().isOk());
    }

    @Test
    void ordinaryUserIsForbidden() throws Exception {
        sync(MANUAL, users.userToken()).andExpect(status().isForbidden());
        assertThat(runs()).isZero();
    }

    @Test
    void anonymousIsUnauthorized() throws Exception {
        mockMvc.perform(post("/api/v1/admin/pricing/stores/" + MANUAL + "/sync")).andExpect(status().isUnauthorized());
    }

    @Test
    void unknownStoreIsNotFound() throws Exception {
        sync("ALPHAMEGA", users.adminToken()).andExpect(status().isNotFound());
    }

    @Test
    void disabledStoreIsAConflict() throws Exception {
        sync(DISABLED, users.adminToken()).andExpect(status().isConflict());
        assertThat(runs()).isZero();
    }

    @Test
    void registeredWoltStoreIsDisabledUntilRollout() throws Exception {
        sync("wolt_plus_discount_shop_havouza", users.adminToken()).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM scrape_run r JOIN store s ON s.id = r.store_id
                WHERE s.wolt_slug = 'plus-discount-shop-havouza'""", Integer.class)).isZero();
    }

    @Test
    void runningSyncIsAConflict() throws Exception {
        SimpleLock held = locks.lock(new LockConfiguration(Instant.now(), "pricing-sync-test_manual",
                Duration.ofMinutes(5), Duration.ZERO)).orElseThrow();
        try {
            sync(MANUAL, users.adminToken()).andExpect(status().isConflict());
        } finally {
            held.unlock();
        }
        assertThat(runs()).isZero();
    }

    private ResultActions sync(String store, String token) throws Exception {
        return mockMvc.perform(post("/api/v1/admin/pricing/stores/" + store + "/sync")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private int runs() {
        return jdbc.queryForObject("""
                SELECT count(*) FROM scrape_run r JOIN store s ON s.id = r.store_id WHERE s.code IN (?, ?)""",
                Integer.class, MANUAL, DISABLED);
    }

    private JsonNode json(ResultActions result) throws Exception {
        return objectMapper.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
