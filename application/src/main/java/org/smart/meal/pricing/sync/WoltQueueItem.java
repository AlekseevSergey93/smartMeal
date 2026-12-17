package org.smart.meal.pricing.sync;

import org.smart.meal.pricing.domain.FailureKind;
import org.smart.meal.pricing.domain.RunStatus;

import java.time.Instant;
import java.util.Comparator;

/** A planned venue and its last durable attempt, if any. */
record WoltQueueItem(String code, Instant dueAt, boolean individual, boolean priority,
                     int attempts, WoltWindow lastWindow, RunStatus status, FailureKind failure, Instant finishedAt) {

    // First pass for every venue before further retries. A due custom cron takes precedence over the shared list.
    static final Comparator<WoltQueueItem> ORDER = Comparator
            .comparingInt((WoltQueueItem item) -> item.lastWindow == WoltWindow.RETRY ? item.attempts : 0)
            .thenComparing(WoltQueueItem::individual, Comparator.reverseOrder())
            .thenComparing(WoltQueueItem::priority, Comparator.reverseOrder())
            .thenComparing(WoltQueueItem::dueAt)
            .thenComparing(WoltQueueItem::code);

    private boolean retryable() {
        return attempts < 4 && failure != null && failure.retryable();
    }

    Instant nextAt(WoltWindow window) {
        if (attempts == 0) {
            return dueAt;
        }
        if (window == WoltWindow.MAIN || !retryable()) {
            return Instant.MAX;
        }
        if (failure == FailureKind.INTERRUPTED) {
            return finishedAt;
        }
        return finishedAt.plusSeconds(30L << (attempts - 1));
    }

    String finalStatus() {
        if (status == RunStatus.SUCCESS) {
            return "SUCCESS";
        }
        return attempts == 0 || status == RunStatus.RUNNING || retryable() || failure == FailureKind.INTERRUPTED
                ? "UNFINISHED" : "FAILED";
    }
}
