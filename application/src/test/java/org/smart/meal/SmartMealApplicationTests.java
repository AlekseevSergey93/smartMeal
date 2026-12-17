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
        assertThat(stores).containsExactlyInAnyOrder("METRO", "SKLAVENITIS_WOLT_KATHOLIKI", "SKLAVENITIS_WOLT_YPSONAS");
        assertThat(runner.storeCodes()).containsExactlyInAnyOrderElementsOf(stores);
        assertThat(stores).allMatch(runner::canSync);
    }
}
