package org.smart.meal.pricing.sync;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.smart.meal.pricing.sync.WoltWindow.MAIN;
import static org.smart.meal.pricing.sync.WoltWindow.RETRY;

class WoltWindowTest {

    @ParameterizedTest
    @CsvSource({"2026-03-29,4", "2026-10-25,6", "2026-12-17,5"})
    void windowsFollowLocalTimesEvenWhenTheClockChanges(LocalDate night, int hours) {
        assertThat(Duration.between(MAIN.start(night), MAIN.end(night))).isEqualTo(Duration.ofHours(hours));
        assertThat(WoltWindow.at(MAIN.start(night))).contains(MAIN);
        assertThat(WoltWindow.at(MAIN.end(night).minusNanos(1))).contains(MAIN);
        assertThat(WoltWindow.at(MAIN.end(night))).isEmpty();
        assertThat(WoltWindow.at(RETRY.start(night).minusSeconds(1))).isEmpty();
        assertThat(WoltWindow.at(RETRY.start(night))).contains(RETRY);
        assertThat(Duration.between(RETRY.start(night), RETRY.end(night))).isEqualTo(Duration.ofMinutes(30));
        assertThat(WoltWindow.at(RETRY.end(night))).isEmpty();
        assertThat(WoltWindow.at(MAIN.start(night.plusDays(1)).minusSeconds(1))).isEmpty();
    }

    @Test
    void individualCronUsesItsFirstOccurrenceInsideEitherWindowAndNeverFallsBackToMidnight() {
        var night = LocalDate.of(2026, 12, 17);
        assertThat(WoltPlan.forNight("A", night, null)).contains(new WoltPlan("A", MAIN.start(night), false));
        assertThat(WoltPlan.forNight("A", night, "-")).isEmpty();
        assertThat(WoltPlan.forNight("A", night, "0 0 5 * * *")).isEmpty();
        assertThat(WoltPlan.forNight("A", night, "0 30 6 * * *")).isEmpty();
        assertThat(WoltPlan.forNight("A", night, "0 0 12 * * *")).isEmpty();
        assertThat(WoltPlan.forNight("A", night, "0 15 5,6 * * *"))
                .contains(new WoltPlan("A", RETRY.start(night).plusSeconds(900), true));
        assertThat(WoltPlan.forNight("A", night, "0 0 4 * * *"))
                .contains(new WoltPlan("A", MAIN.start(night).plusSeconds(14400), true));
    }

    @Test
    void cronAtSkippedTimeIsAbsentAndRepeatedTimeIsScheduledOnce() {
        String cron = "0 30 3 * * *";
        assertThat(WoltPlan.forNight("A", LocalDate.of(2026, 3, 29), cron)).isEmpty();
        var autumn = LocalDate.of(2026, 10, 25);
        var due = WoltPlan.forNight("A", autumn, cron).orElseThrow().dueAt();
        assertThat(due.atZone(WoltWindow.ZONE).toLocalTime()).isEqualTo(LocalTime.of(3, 30));
        assertThat(due).isEqualTo(autumn.atTime(3, 30).atZone(WoltWindow.ZONE).withEarlierOffsetAtOverlap().toInstant());
    }
}
