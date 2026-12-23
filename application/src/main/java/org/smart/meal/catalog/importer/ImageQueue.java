package org.smart.meal.catalog.importer;

import org.smart.meal.catalog.RecipeSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;

/** All writes are short transactions. The runner owns the source lock, including between transactions. */
@Component
class ImageQueue {
    enum Batch { DEFAULT, LOCAL, PILOT, BULK }

    record Job(UUID id, String code, String url, String path, int step) {
        boolean cover() { return step == 0; }
    }

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;

    ImageQueue(JdbcTemplate jdbc, TransactionTemplate transactions) {
        this.jdbc = jdbc;
        this.transactions = transactions;
    }

    void synchronize(RecipeSource source, Batch batch) {
        // Refresh changed sources only. A REPARSE with the same URL preserves the path and all attempts.
        jdbc.update("""
                INSERT INTO catalog_image_job (recipe_id, source, url, image_path, local_file, status)
                SELECT r.id, r.source, r.source_image_url, r.image_path, r.image_path IS NOT NULL,
                       CASE WHEN r.image_path IS NULL AND (nullif(trim(r.source_image_url), '') IS NULL
                              OR r.source_image_url ~ '/no_img[.]jpg([?#]|$)') THEN 'NO_SOURCE' ELSE 'PENDING' END
                FROM recipe r LEFT JOIN catalog_image_job old ON old.recipe_id = r.id
                WHERE r.source = ? AND (old.recipe_id IS NULL OR old.url IS DISTINCT FROM r.source_image_url
                      OR old.image_path IS DISTINCT FROM r.image_path)
                ON CONFLICT (recipe_id) DO UPDATE SET url = excluded.url, image_path = excluded.image_path,
                    local_file = excluded.local_file, status = excluded.status, attempts = 0, retry_at = NULL,
                    last_error = NULL, input_bytes = NULL, webp_bytes = NULL, checked_media = false, updated_at = now()
                """, source.name());
        if (batch == Batch.LOCAL) {
            // A preceding manual run may have converted files without checking the web server.
            jdbc.update("""
                    UPDATE catalog_image_job SET status = 'PENDING'
                    WHERE source = ? AND local_file AND status = 'COMPLETED' AND NOT checked_media
                    """, source.name());
        }
    }

    List<Job> next(RecipeSource source, Batch batch, int limit) {
        return jdbc.query("""
                SELECT j.recipe_id, r.code, j.url, j.image_path FROM catalog_image_job j
                JOIN recipe r ON r.id = j.recipe_id
                WHERE j.source = ? AND (? <> 'LOCAL' OR j.local_file)
                  AND (? <> 'PILOT' OR NOT j.local_file)
                  AND (j.status IN ('PENDING','PROCESSING') OR (j.status = 'RETRY' AND j.retry_at <= now()))
                ORDER BY j.local_file DESC, j.attempts, r.created_at, j.recipe_id LIMIT ?
                """, (rs, i) -> new Job(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
                rs.getString(4), 0), source.name(), batch.name(), batch.name(), limit);
    }

    List<Job> steps(RecipeSource source, int limit) {
        return jdbc.query("""
                SELECT s.id, r.code, s.source_image_url, s.number FROM recipe_step s
                JOIN recipe r ON r.id = s.recipe_id
                WHERE r.source = ? AND s.image_path IS NULL AND s.source_image_url IS NOT NULL
                  AND s.source_image_url !~ '/no_img[.]jpg([?#]|$)'
                ORDER BY r.created_at, r.id, s.number LIMIT ?
                """, (rs, i) -> new Job(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
                null, rs.getInt(4)), source.name(), limit);
    }

    List<String> cached(RecipeSource source, String url) {
        return jdbc.queryForList("""
                SELECT j.image_path FROM catalog_image_job j JOIN recipe r ON j.recipe_id = r.id
                WHERE j.source = ? AND j.url = ? AND j.status = 'COMPLETED'
                  AND r.source_image_url = j.url AND r.image_path = j.image_path
                """, String.class, source.name(), url);
    }

    void start(Job job) {
        jdbc.update("""
                UPDATE catalog_image_job SET status = 'PROCESSING', updated_at = now(), retry_at = NULL
                WHERE recipe_id = ?
                """, job.id());
    }

    void fail(Job job, String error, boolean retryable) {
        jdbc.update("""
                UPDATE catalog_image_job SET attempts = attempts + 1,
                    status = CASE WHEN ? AND attempts < 2 THEN 'RETRY' ELSE 'FAILED' END,
                    retry_at = CASE WHEN ? AND attempts < 2 THEN now() + (attempts + 1) * interval '10 min' END,
                    last_error = left(?, 300), updated_at = now() WHERE recipe_id = ?
                """, retryable, retryable, error, job.id());
    }

    void defer(Job job, int status, boolean managed) {
        if (managed) {
            jdbc.update("""
                    UPDATE catalog_image_run r SET state = CASE WHEN ? = 429 AND EXISTS (
                       SELECT 1 FROM catalog_source_pause p WHERE p.source = r.source AND p.consecutive_429 < 3)
                       THEN 'WAITING' ELSE 'BLOCKED' END, updated_at = now()
                    WHERE source = (SELECT source FROM catalog_image_job WHERE recipe_id = ?)
                    """, status, job.id());
        }
        jdbc.update("""
                UPDATE catalog_image_job SET status = 'PENDING', last_error = ?, updated_at = now()
                WHERE recipe_id = ?
                """, "HTTP " + status, job.id());
    }

    void complete(Job job, String path, Long input, long bytes, boolean checked) {
        if (!job.cover()) {
            jdbc.update("""
                    UPDATE recipe_step SET image_path = ? WHERE id = ? AND image_path IS NULL AND source_image_url = ?
                    """, path, job.id(), job.url());
            return;
        }
        transactions.executeWithoutResult(tx -> {
            int rows = jdbc.update("""
                    UPDATE recipe SET image_path = ?, updated_at = now() WHERE id = ?
                      AND source_image_url IS NOT DISTINCT FROM ? AND image_path IS NOT DISTINCT FROM ?
                    """, path, job.id(), job.url(), job.path());
            if (rows == 0) {
                // A concurrent edit won. Reconcile from the recipe on the next batch.
                jdbc.update("DELETE FROM catalog_image_job WHERE recipe_id = ?", job.id());
            } else {
                jdbc.update("""
                        UPDATE catalog_image_job SET image_path = ?, status = 'COMPLETED', updated_at = now(),
                            input_bytes = ?, webp_bytes = ?, last_error = NULL, checked_media = ?
                        WHERE recipe_id = ?
                        """, path, input, bytes, checked, job.id());
            }
            String obsolete = rows == 0 ? path : job.path();
            if (obsolete != null && !path.equals(job.path())) {
                jdbc.update("INSERT INTO catalog_image_cleanup (path) VALUES (?) ON CONFLICT DO NOTHING", obsolete);
            }
        });
    }

    List<String> unreferenced() {
        return jdbc.queryForList("""
                SELECT path FROM catalog_image_cleanup c
                WHERE NOT EXISTS (SELECT FROM recipe WHERE image_path = c.path)
                  AND NOT EXISTS (SELECT FROM recipe_step WHERE image_path = c.path)
                """, String.class);
    }

    void cleaned(String path) {
        jdbc.update("DELETE FROM catalog_image_cleanup WHERE path = ?", path);
    }
}
