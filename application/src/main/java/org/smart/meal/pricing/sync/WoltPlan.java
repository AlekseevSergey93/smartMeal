package org.smart.meal.pricing.sync;

import org.springframework.scheduling.support.CronExpression;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;

/** A venue has at most one scheduled import per local night, even if a cron fires repeatedly. */
record WoltPlan(String code, Instant dueAt, boolean individual) {

    static Optional<WoltPlan> forNight(String code, LocalDate night, String cron) {
        if (cron == null || cron.isBlank()) {
            return Optional.of(new WoltPlan(code, WoltWindow.MAIN.start(night), false));
        }
        if (PricingProperties.DISABLED.equals(cron)) {
            return Optional.empty();
        }
        CronExpression expression = CronExpression.parse(cron);
        for (WoltWindow window : WoltWindow.values()) {
            var next = expression.next(window.start(night).minusSeconds(1).atZone(WoltWindow.ZONE));
            if (next != null && next.toInstant().isBefore(window.end(night))) {
                return Optional.of(new WoltPlan(code, next.toInstant(), true));
            }
        }
        return Optional.empty();
    }
}
