package org.smart.meal.pricing.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

/** One synchronization run of a store and its outcome. */
@Getter
@Entity
@Table(name = "scrape_run")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ScrapeRun {

    @Id
    private UUID id;

    @Column(name = "store_id", nullable = false, updatable = false)
    private UUID storeId;

    @Column(name = "started_at", nullable = false, updatable = false)
    private OffsetDateTime startedAt;

    @Column(name = "finished_at")
    private OffsetDateTime finishedAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private RunStatus status;

    @Column(name = "items_found")
    private Integer itemsFound;

    private Integer added;

    private Integer removed;

    @Column(name = "price_changed")
    private Integer priceChanged;

    private String error;

    public enum Trigger { UNKNOWN, MANUAL, SCHEDULED, WOLT_NIGHT }

    @Enumerated(EnumType.STRING)
    @Column(name = "trigger_type", updatable = false)
    private Trigger triggerType;

    @Enumerated(EnumType.STRING)
    @Column(name = "failure_kind")
    private FailureKind failureKind;

    @Column(name = "wolt_night", updatable = false)
    private LocalDate woltNight;

    @Column(name = "wolt_attempt", updatable = false)
    private Integer woltAttempt;

    @Column(name = "wolt_window", updatable = false)
    private String woltWindow;

    public ScrapeRun(UUID storeId, OffsetDateTime startedAt, Trigger triggerType) {
        this.triggerType = triggerType;
        this.id = UUID.randomUUID();
        this.storeId = storeId;
        this.startedAt = startedAt;
        this.status = RunStatus.RUNNING;
    }

    public void assignWoltAttempt(LocalDate night, int attempt, String window) {
        this.woltNight = night;
        this.woltAttempt = attempt;
        this.woltWindow = window;
    }

    public void succeed(int itemsFound, int added, int removed, int priceChanged, OffsetDateTime at) {
        this.itemsFound = itemsFound;
        this.added = added;
        this.removed = removed;
        this.priceChanged = priceChanged;
        finish(RunStatus.SUCCESS, null, at);
    }

    public void abort(int itemsFound, String reason, OffsetDateTime at) {
        this.itemsFound = itemsFound;
        this.failureKind = FailureKind.SANITY;
        finish(RunStatus.ABORTED, reason, at);
    }

    public void fail(FailureKind kind, String error, OffsetDateTime at) {
        this.failureKind = kind;
        finish(RunStatus.FAILED, error, at);
    }

    private void finish(RunStatus status, String error, OffsetDateTime at) {
        if (this.status != RunStatus.RUNNING) {
            throw new IllegalStateException("Run " + id + " is already " + this.status);
        }
        this.status = status;
        this.error = error;
        this.finishedAt = at;
    }
}
