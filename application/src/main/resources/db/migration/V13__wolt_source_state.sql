ALTER TABLE scrape_run ADD COLUMN failure_kind VARCHAR(32);

-- All Wolt hosts and callers share one row. A request holds its row lock only for the HTTP exchange.
CREATE TABLE wolt_source_state (
    id              INTEGER PRIMARY KEY CHECK (id = 1),
    next_request_at TIMESTAMPTZ NOT NULL DEFAULT 'epoch',
    retry_at        TIMESTAMPTZ NOT NULL DEFAULT 'epoch',
    consecutive_429 INTEGER NOT NULL DEFAULT 0 CHECK (consecutive_429 >= 0),
    stopped_until   TIMESTAMPTZ NOT NULL DEFAULT 'epoch',
    blocked_status  INTEGER CHECK (blocked_status IN (401, 403))
);

INSERT INTO wolt_source_state (id) VALUES (1);

CREATE TABLE wolt_access_alert (
    id          BIGSERIAL PRIMARY KEY,
    occurred_at TIMESTAMPTZ NOT NULL,
    http_status INTEGER NOT NULL CHECK (http_status IN (401, 403))
);
