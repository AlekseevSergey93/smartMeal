package org.smart.meal.pricing.sync;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Optional;

/** Local wall-clock boundaries, including the four- and six-hour main windows on DST transitions. */
public enum WoltWindow {
    MAIN(LocalTime.MIDNIGHT, LocalTime.of(5, 0)),
    RETRY(LocalTime.of(6, 0), LocalTime.of(6, 30));

    public static final ZoneId ZONE = ZoneId.of("Asia/Nicosia");
    private final LocalTime start;
    private final LocalTime end;

    WoltWindow(LocalTime start, LocalTime end) {
        this.start = start;
        this.end = end;
    }

    public Instant start(LocalDate day) {
        return day.atTime(start).atZone(ZONE).toInstant();
    }

    public Instant end(LocalDate day) {
        return day.atTime(end).atZone(ZONE).toInstant();
    }

    public static Optional<WoltWindow> at(Instant instant) {
        LocalTime time = instant.atZone(ZONE).toLocalTime();
        for (WoltWindow window : values()) {
            if (!time.isBefore(window.start) && time.isBefore(window.end)) {
                return Optional.of(window);
            }
        }
        return Optional.empty();
    }
}
