package org.smart.meal.pricing;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WoltStoresMigrationTest {

    @Test
    void upgradingFromV11PreservesBothBranchCataloguesAndHistory() {
        try (var postgres = new PostgreSQLContainer<>("postgres:17")) {
            postgres.start();
            var dataSource = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
            Flyway.configure().dataSource(dataSource).target("11").load().migrate();
            var jdbc = new JdbcTemplate(dataSource);
            jdbc.update("UPDATE store SET enabled = false, min_order = 8 WHERE code = 'SKLAVENITIS_WOLT_YPSONAS'");
            jdbc.update("""
                    INSERT INTO store_product (id, store_id, external_id, name_original, regular_price,
                                               is_deleted, first_seen_at, last_seen_at)
                    SELECT gen_random_uuid(), id, 'same-id', 'Milk', 2, false, now(), now()
                    FROM store WHERE type = 'ONLINE'""");
            jdbc.update("""
                    INSERT INTO price_history (store_product_id, regular_price, captured_at)
                    SELECT id, regular_price, now() FROM store_product""");
            String history = """
                    SELECT s.id, s.code, s.enabled, s.min_order, p.id AS product_id, p.external_id,
                           h.id AS history_id, h.regular_price, h.captured_at
                    FROM store s JOIN store_product p ON p.store_id = s.id
                    JOIN price_history h ON h.store_product_id = p.id ORDER BY s.code""";
            var before = jdbc.queryForList(history);
            assertThat(before).hasSize(2);

            Flyway.configure().dataSource(dataSource).target("12").load().migrate();

            assertThat(jdbc.queryForList(history)).isEqualTo(before);
            assertThat(jdbc.queryForObject("SELECT count(DISTINCT wolt_slug) FROM store", Integer.class)).isEqualTo(53);
            assertThat(jdbc.queryForList("SELECT code FROM store WHERE wolt_slug IS NULL", String.class))
                    .containsExactly("METRO");
            assertThat(jdbc.queryForList("SELECT wolt_slug FROM store WHERE type = 'ONLINE' AND enabled", String.class))
                    .containsExactly("sklavenitis-katholiki");
            assertThat(jdbc.queryForObject("SELECT wolt_slug FROM store WHERE code = 'SKLAVENITIS_WOLT_YPSONAS'",
                    String.class)).isEqualTo("sklavenitis-ypsonas");
            jdbc.update("""
                    INSERT INTO store (id, code, name, type, locale, enabled)
                    VALUES (gen_random_uuid(), repeat('X', 48), 'Another direct store', 'OFFLINE', 'en', false)""");
            assertThatThrownBy(() -> jdbc.update("UPDATE store SET wolt_slug = 'sklavenitis-ypsonas' WHERE code = 'METRO'"))
                    .isInstanceOf(DuplicateKeyException.class);
        }
    }
}
