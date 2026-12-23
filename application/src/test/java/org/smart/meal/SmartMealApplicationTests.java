package org.smart.meal;

import org.junit.jupiter.api.Test;
import org.smart.meal.pricing.sync.StoreSyncRunner;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class SmartMealApplicationTests {

    @Test
    void seededStoresMatchRegisteredScrapers(@Autowired JdbcTemplate jdbc, @Autowired StoreSyncRunner runner) {
        var stores = jdbc.queryForList("SELECT code FROM store", String.class);
        assertThat(stores).hasSize(54);
        assertThat(jdbc.queryForList("SELECT code FROM store WHERE wolt_slug IS NULL", String.class))
                .containsExactly("METRO");
        assertThat(jdbc.queryForList("SELECT wolt_slug FROM store WHERE wolt_slug IS NOT NULL", String.class))
                .hasSize(53).doesNotHaveDuplicates();
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM store
                WHERE code = 'WOLT_' || upper(replace(wolt_slug, '-', '_'))
                  AND base_url = 'https://wolt.com/en/cyp/limassol/venue/' || wolt_slug
                  AND type = 'ONLINE' AND locale = 'en' AND fees_excluded""", Integer.class))
                .isEqualTo(51);
        assertThat(runner.storeCodes()).containsExactlyInAnyOrderElementsOf(stores);
        assertThat(stores).filteredOn(runner::canSync).hasSize(26).contains("METRO");
        assertThat(jdbc.queryForList("SELECT wolt_slug FROM store WHERE enabled AND wolt_slug IS NOT NULL", String.class))
                .containsExactlyInAnyOrder("the-fresh-market-mas", "metro-express-agias-fylaxeos",
                        "metro-express-mouttagiaka", "alion-and-more-limassol", "wolt-market-limassol-west1",
                        "wolt-market-agios-athanasios", "froutaria-loizos", "4-ways-market",
                        "the-fresh-market-mas-germasogeia", "sklavenitis-ypsonas",
                        "wolt-market-limassol-central", "plus-discount-shop-havouza", "sklavenitis-katholiki",
                        "plus-discount-shop-germasogeia", "plus-discount-shop-misiaouli", "all-organic-kolonakiou",
                        "berezka-retail-germasogeia", "fresh-market-limassol",
                        "berezka-cuisine-store-modestou-panteli", "alpha-sigma-supermarket",
                        "berezka-store-four-seasons", "berezka-pafou-retail", "kamboh-mini-market",
                        "freska-supermaket", "damn-mini-market");
    }
}
