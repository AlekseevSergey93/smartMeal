package org.smart.meal.pricing.sync;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SanityCheckTest {

    private static final double RATIO = 0.2;

    @Test
    void emptyScrapeIsAlwaysAViolation() {
        assertThat(SanityCheck.violation(0, 0, 0, RATIO)).hasValueSatisfying(r -> assertThat(r).contains("empty"));
        assertThat(SanityCheck.violation(0, 100, 100, RATIO)).isPresent();
    }

    @Test
    void firstRunOfAStoreHasNothingToLose() {
        assertThat(SanityCheck.violation(50, 0, 0, RATIO)).isEmpty();
    }

    @Test
    void disappearedShareUpToTheLimitIsAccepted() {
        assertThat(SanityCheck.violation(80, 100, 20, RATIO)).isEmpty();
    }

    @Test
    void disappearedShareAboveTheLimitIsAViolation() {
        assertThat(SanityCheck.violation(79, 100, 21, RATIO))
                .hasValueSatisfying(r -> assertThat(r).contains("21").contains("100"));
    }
}
