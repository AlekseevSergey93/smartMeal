package org.smart.meal;

import org.junit.jupiter.api.Test;
import org.smart.meal.pricing.sync.StoreSyncRunner;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class SmartMealApplicationTests {

    @Test
    @Transactional
    void legacyV8UpgradeRetainsTheDisabledSource(@Autowired JdbcTemplate jdbc) throws IOException {
        Integer checksum = jdbc.queryForObject("SELECT checksum FROM flyway_schema_history WHERE version = '8'",
                Integer.class);
        jdbc.update("UPDATE flyway_schema_history SET checksum = -761494409 WHERE version = '8'");
        jdbc.execute("ALTER TABLE store DROP CONSTRAINT store_type_check");
        jdbc.execute("ALTER TABLE store ADD CONSTRAINT store_type_check CHECK (type IN ('ONLINE','OFFLINE','REFERENCE'))");
        jdbc.update("""
                INSERT INTO store (id, code, name, type, locale, enabled)
                VALUES ('5c0d6f3e-8f3a-4c41-9a51-6d1b8e0a0002', 'EKALATHI', 'Legacy', 'REFERENCE', 'en', true)""");
        jdbc.execute(new ClassPathResource("db/maintenance/legacy_v8.sql").getContentAsString(StandardCharsets.UTF_8));
        assertThat(jdbc.queryForMap("SELECT enabled, type FROM store WHERE code = 'EKALATHI'"))
                .containsEntry("enabled", false).containsEntry("type", "OFFLINE");
        assertThat(jdbc.queryForObject("SELECT checksum FROM flyway_schema_history WHERE version = '8'", Integer.class))
                .isEqualTo(checksum);
    }

    @Test
    void seededStoresMatchRegisteredScrapers(@Autowired JdbcTemplate jdbc, @Autowired StoreSyncRunner runner) {
        var stores = jdbc.queryForList("SELECT code FROM store", String.class);
        assertThat(stores).containsExactlyInAnyOrder("METRO", "SKLAVENITIS_WOLT_KATHOLIKI", "SKLAVENITIS_WOLT_YPSONAS");
        assertThat(runner.storeCodes()).containsExactlyInAnyOrderElementsOf(stores);
        assertThat(stores).allMatch(runner::canSync);
    }
}
