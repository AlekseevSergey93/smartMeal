package org.smart.meal.pricing.scraper;

import org.junit.jupiter.api.Test;
import org.smart.meal.TestcontainersConfiguration;
import org.smart.meal.pricing.domain.FailureKind;
import org.smart.meal.pricing.sync.WoltWindow;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@SpringBootTest(properties = "smartmeal.pricing.wolt-scheduling-enabled=true")
@Import(TestcontainersConfiguration.class)
class WoltSchedulingTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class Night {
        @Bean
        @Primary
        Clock nightClock() {
            return Clock.fixed(WoltWindow.MAIN.start(LocalDate.of(2026, 10, 25)).plusSeconds(3600), ZoneOffset.UTC);
        }

        @Bean
        @Primary
        WoltHttpClient offlineClient() throws ScraperException {
            var http = mock(WoltHttpClient.class);
            when(http.get(any(), any(), any())).thenThrow(new ScraperException(FailureKind.NOT_FOUND, "Test venue"));
            return http;
        }
    }

    @Test
    void springAutomaticallyResumesTheDefaultQueueWhenStartingInsideTheMainWindow(@Autowired JdbcTemplate jdbc) {
        await().atMost(10, TimeUnit.SECONDS).untilAsserted(() -> assertThat(jdbc.queryForList("""
                SELECT s.code FROM scrape_run r JOIN store s ON r.store_id = s.id
                WHERE r.wolt_night = DATE '2026-10-25' AND r.wolt_attempt = 1 AND r.wolt_window = 'MAIN'
                  AND r.failure_kind = 'NOT_FOUND'""", String.class))
                .containsExactlyInAnyOrder("SKLAVENITIS_WOLT_KATHOLIKI", "SKLAVENITIS_WOLT_YPSONAS"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM wolt_queue", Integer.class)).isEqualTo(2);
    }
}
