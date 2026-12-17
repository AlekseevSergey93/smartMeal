CREATE TABLE wolt_night (
    night       DATE PRIMARY KEY,
    finished_at TIMESTAMPTZ,
    planned     INTEGER NOT NULL DEFAULT 0,
    succeeded   INTEGER,
    failed      INTEGER,
    unfinished  INTEGER,
    CHECK (finished_at IS NULL OR planned = succeeded + failed + unfinished)
);

CREATE TABLE wolt_queue (
    night        DATE NOT NULL REFERENCES wolt_night(night),
    store_id     UUID NOT NULL REFERENCES store(id),
    due_at       TIMESTAMPTZ NOT NULL,
    individual   BOOLEAN NOT NULL,
    priority     BOOLEAN NOT NULL,
    final_status VARCHAR(16) CHECK (final_status IN ('SUCCESS', 'FAILED', 'UNFINISHED')),
    PRIMARY KEY (night, store_id)
);

-- The attempt is the scrape_run itself. Its success is committed atomically with the catalogue.
ALTER TABLE scrape_run
    ADD COLUMN wolt_night DATE,
    ADD COLUMN wolt_attempt INTEGER CHECK (wolt_attempt BETWEEN 1 AND 4),
    ADD COLUMN wolt_window VARCHAR(8) CHECK (wolt_window IN ('MAIN', 'RETRY')),
    ADD CONSTRAINT ck_wolt_attempt CHECK (num_nonnulls(wolt_night, wolt_attempt, wolt_window) IN (0, 3)),
    ADD CONSTRAINT fk_wolt_queue FOREIGN KEY (wolt_night, store_id) REFERENCES wolt_queue(night, store_id);

CREATE UNIQUE INDEX uq_wolt_attempt ON scrape_run (wolt_night, store_id, wolt_attempt)
    WHERE wolt_night IS NOT NULL;
