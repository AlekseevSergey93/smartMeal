package org.smart.meal.pricing.sync;

import java.time.Instant;
import java.time.LocalDate;

record WoltAttempt(LocalDate night, WoltWindow window, int number) {

    Instant deadline() {
        return window.end(night);
    }
}
