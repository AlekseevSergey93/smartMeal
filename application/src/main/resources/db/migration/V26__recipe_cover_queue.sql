-- The runner holds a per-source advisory lock for one batch. Interrupted PROCESSING rows
-- are eligible again as soon as the next runner acquires that lock.
CREATE TABLE catalog_image_job (
    recipe_id UUID PRIMARY KEY REFERENCES recipe(id) ON DELETE CASCADE,
    source VARCHAR(16) NOT NULL,
    url VARCHAR(1024),
    image_path VARCHAR(512),
    local_file BOOLEAN NOT NULL,
    status VARCHAR(16) NOT NULL CHECK (status IN
        ('PENDING','PROCESSING','COMPLETED','RETRY','FAILED','NO_SOURCE')),
    attempts INT NOT NULL DEFAULT 0,
    retry_at TIMESTAMPTZ,
    last_error VARCHAR(300),
    input_bytes BIGINT,
    webp_bytes BIGINT,
    checked_media BOOLEAN NOT NULL DEFAULT false,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX catalog_image_cache ON catalog_image_job(source, url) WHERE status = 'COMPLETED';
CREATE INDEX catalog_image_pending ON catalog_image_job(source, status, retry_at);
CREATE INDEX recipe_image_refs ON recipe(image_path) WHERE image_path IS NOT NULL;
CREATE INDEX step_image_refs ON recipe_step(image_path) WHERE image_path IS NOT NULL;

-- Inserted in the same transaction as the path change, consumed only after commit.
CREATE TABLE catalog_image_cleanup (
    path VARCHAR(512) PRIMARY KEY
);

-- Only the explicitly enabled VDS timer owns this state. A normal IMAGES invocation is one batch.
CREATE TABLE catalog_image_run (
    source VARCHAR(16) PRIMARY KEY,
    phase VARCHAR(12) NOT NULL DEFAULT 'LOCAL' CHECK (phase IN ('LOCAL','PILOT','BULK')),
    state VARCHAR(16) NOT NULL DEFAULT 'WAITING' CHECK (state IN
        ('WAITING','RUNNING','BLOCKED','FAILED','DONE','PAUSED')),
    started_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    disk_bytes BIGINT
);

CREATE VIEW monitoring.image_jobs AS
SELECT j.source, r.code, j.status, j.local_file, j.attempts, j.retry_at, j.last_error,
       j.input_bytes, j.webp_bytes, j.checked_media, j.updated_at
FROM catalog_image_job j JOIN recipe r ON r.id = j.recipe_id;

CREATE VIEW monitoring.image_progress AS
WITH counts AS (
    SELECT source,
           count(*) FILTER (WHERE status <> 'NO_SOURCE') AS total,
           count(*) FILTER (WHERE status = 'NO_SOURCE') AS no_source,
           count(*) FILTER (WHERE status = 'COMPLETED') AS ready,
           count(*) FILTER (WHERE status = 'COMPLETED' AND local_file) AS converted,
           count(*) FILTER (WHERE status = 'COMPLETED' AND NOT local_file
                            AND updated_at > now() - interval '1 hour') AS per_hour,
           count(*) FILTER (WHERE status = 'RETRY') AS retries,
           count(*) FILTER (WHERE status = 'FAILED') AS failed,
           count(*) FILTER (WHERE status IN ('PENDING','PROCESSING')) AS pending,
           count(*) FILTER (WHERE checked_media) AS checked,
           sum(input_bytes) AS input_bytes, sum(webp_bytes) AS webp_bytes,
           max(updated_at) AS activity, min(retry_at) AS next_retry
    FROM catalog_image_job GROUP BY source
)
SELECT c.*, r.phase, r.state, r.disk_bytes, r.updated_at AS last_batch, p.retry_at AS cooldown,
       round(100.0 * ready / nullif(total, 0), 2) AS percent,
       round((pending + retries) * 3600.0 / nullif(per_hour, 0)) AS eta_seconds,
       (r.state IN ('RUNNING','WAITING') AND greatest(c.activity, r.updated_at,
           p.retry_at, CASE WHEN pending = 0 THEN next_retry END) < now() - interval '15 minutes') AS stalled
FROM counts c LEFT JOIN catalog_image_run r USING (source)
LEFT JOIN catalog_source_pause p USING (source);
