-- Also installed by the standalone worker before the API rollout. Safe for Flyway to replay.
-- A fallback never changes a source recipe or the original IMAGES queue.
CREATE TABLE IF NOT EXISTS catalog_cover_search (
    recipe_id uuid PRIMARY KEY REFERENCES recipe(id) ON DELETE CASCADE,
    state text NOT NULL DEFAULT 'PENDING' CHECK (state IN
        ('PENDING','PROCESSING','RETRY','REVIEW','APPROVED','COMPLETED','NO_MATCH','FAILED','SKIPPED')),
    attempts integer NOT NULL DEFAULT 0,
    retry_at timestamptz,
    updated_at timestamptz NOT NULL DEFAULT now(),
    fingerprint text,
    query text,
    reason text,
    candidate jsonb,
    reviewed boolean NOT NULL DEFAULT false,
    image_path text UNIQUE,
    webp_bytes bigint,
    CHECK (state <> 'COMPLETED' OR (image_path IS NOT NULL AND webp_bytes > 0
        AND candidate IS NOT NULL AND candidate ?& ARRAY['page','author','license','licenseUrl','sha1','url'])),
    CHECK (state NOT IN ('REVIEW','APPROVED') OR candidate IS NOT NULL)
);
CREATE UNIQUE INDEX IF NOT EXISTS catalog_cover_used
    ON catalog_cover_search ((candidate->>'sha1')) WHERE state = 'COMPLETED';
CREATE INDEX IF NOT EXISTS catalog_cover_pending ON catalog_cover_search(state, retry_at);

-- Keep backoff when a timer fires or the VDS reboots. Independent upstreams have independent budgets.
CREATE TABLE IF NOT EXISTS catalog_cover_limit (
    provider text PRIMARY KEY, resume_at timestamptz NOT NULL, reason text NOT NULL
);

CREATE OR REPLACE VIEW catalog_cover_input AS
SELECT r.id, r.created_at, t.title, coalesce(nullif(t.description,t.title),'') AS description,
       (SELECT string_agg(i.name, ', ' ORDER BY i.position)
          FROM recipe_ingredient i WHERE i.recipe_id=r.id) AS ingredients,
       (SELECT string_agg(st.text, ' ' ORDER BY s.number) FROM recipe_step s
          JOIN recipe_step_i18n st ON st.step_id=s.id AND st.locale='ru' WHERE s.recipe_id=r.id) AS steps
FROM recipe r JOIN recipe_i18n t ON t.recipe_id=r.id AND t.locale='ru'
WHERE r.status <> 'HIDDEN' AND r.duplicate_of IS NULL AND r.image_path IS NULL
  AND (nullif(trim(r.source_image_url),'') IS NULL OR r.source_image_url ~ '/no_img[.]jpg([?#]|$)');

-- Inputs are read only for the current batch or the recipe ids on one API page.
CREATE OR REPLACE VIEW catalog_cover_recipe AS
SELECT i.*, md5(jsonb_build_array(title,description,ingredients,steps)::text) AS fingerprint
FROM catalog_cover_input i;

CREATE OR REPLACE VIEW monitoring.cover_search AS
SELECT c.recipe_id, r.code, t.title, c.state, c.reason, c.query, c.attempts, c.retry_at, c.updated_at,
       c.candidate->>'page' AS page, c.candidate->>'license' AS license,
       c.candidate->>'author' AS author, c.candidate->>'provider' AS provider,
       c.webp_bytes, c.reviewed
FROM catalog_cover_search c JOIN recipe r ON r.id=c.recipe_id
JOIN recipe_i18n t ON t.recipe_id=r.id AND t.locale='ru';

CREATE OR REPLACE VIEW monitoring.cover_limits AS
SELECT provider, resume_at, reason FROM catalog_cover_limit WHERE resume_at > now();
