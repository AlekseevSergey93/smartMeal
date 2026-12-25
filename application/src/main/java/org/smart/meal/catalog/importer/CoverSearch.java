package org.smart.meal.catalog.importer;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.smart.meal.catalog.importer.CoverVision.*;

/** Independent batch command. A session lock protects the queue, never a transaction over HTTP. */
public final class CoverSearch {
    private final JdbcTemplate db;
    private final CoverSources sources;
    private final CoverRequests requests;
    private final CoverVision vision;
    private final CoverStorage storage;

    CoverSearch(JdbcTemplate db, CoverSources sources, CoverRequests requests, CoverVision vision, CoverStorage storage) {
        this.db=db;
        this.sources=sources;
        this.requests=requests;
        this.vision=vision;
        this.storage=storage;
    }

    public static void main(String[] args) throws Exception {
        String password = Files.readString(Path.of("/run/secrets/cover_db")).strip();
        try (var connection = new SingleConnectionDataSource("jdbc:postgresql://postgres:5432/smart_meal"
                + "?connectTimeout=10&socketTimeout=60&ApplicationName=cover-search","smartmeal_cover", password,true)) {
            var jdbc = new JdbcTemplate(connection);
            var requests = new CoverRequests(jdbc);
            var vision = new CoverVision(URI.create("http://cover-vision:11434/api/chat"));
            var storage = new CoverStorage(Path.of("/covers"), URI.create("http://web:8080/media/"),requests);
            var worker = new CoverSearch(jdbc,new CoverSources(requests),requests,vision,storage);
            worker.run(60);
        }
    }

    record Recipe(UUID id, String title, String description, String ingredients, String steps, String fingerprint) {
        String prompt() {
            String method = steps.length()<=1100 ? steps : steps.substring(0,500) + " … "
                    + steps.substring(steps.length()-600);
            return title + "\n" + shortText(description,400) + "\nIngredients: " + shortText(ingredients,700)
                    + "\nPreparation: " + method;
        }
    }

    void run(int limit) throws IOException {
        if (!Boolean.TRUE.equals(db.queryForObject(
                "SELECT pg_try_advisory_lock(hashtext('smartmeal.cover.search'))",Boolean.class))) return;
        try {
            // The input view projects the large text columns only when explicitly selected.
            db.update("""
                    INSERT INTO catalog_cover_search(recipe_id)
                    SELECT id FROM catalog_cover_input ON CONFLICT DO NOTHING
                    """);
            db.update("""
                    UPDATE catalog_cover_search c SET state='SKIPPED', reason='Source or visibility changed',
                        updated_at=now() WHERE state IN ('PENDING','APPROVED','PROCESSING','RETRY','REVIEW')
                        AND NOT EXISTS (SELECT FROM catalog_cover_input i WHERE i.id=c.recipe_id)
                    """);
            // Mix one due retry with three new jobs. The time limit may cut a batch short,
            // so ordering all untried recipes first would starve retries for the entire backlog.
            List<UUID> jobs = db.queryForList("""
                    SELECT c.recipe_id FROM catalog_cover_search c JOIN catalog_cover_input i ON i.id=c.recipe_id
                    WHERE state IN ('PENDING','APPROVED','PROCESSING') OR (state='RETRY' AND retry_at<=now())
                    ORDER BY reviewed DESC, (state='PROCESSING') DESC,
                        (row_number() OVER (PARTITION BY state,reviewed ORDER BY retry_at, i.created_at DESC, c.recipe_id)-1)
                        * CASE WHEN state='RETRY' THEN 3 ELSE 1 END,
                        (state='RETRY') DESC, c.recipe_id
                    LIMIT ?
                    """,UUID.class,limit);
            if (requests.paused("worker")) return;
            long end = System.nanoTime()+Duration.ofMinutes(15).toNanos();
            int errors = 0;
            for (UUID id : jobs) {
                if (Thread.currentThread().isInterrupted() || System.nanoTime()>end || requests.paused("wikimedia")) break;
                try {
                    handle(id);
                    errors = 0;
                } catch (IOException e) {
                    var reason = shortText(e.getMessage()==null ? "I/O failure" : e.getMessage(), 250);
                    db.update("""
                            UPDATE catalog_cover_search SET state=CASE WHEN attempts>=4 THEN 'FAILED' ELSE 'RETRY' END,
                                retry_at=now()+interval '10 minutes'*greatest(attempts,1),reason=?,updated_at=now()
                            WHERE recipe_id=? AND state='PROCESSING'
                            """, reason,id);
                    System.err.println(id + " " + reason);
                    if (++errors >= 3) {
                        requests.pause("worker","Three consecutive failures",300);
                        break;
                    }
                }
            }
        } finally {
            db.execute("SELECT pg_advisory_unlock(hashtext('smartmeal.cover.search'))");
        }
    }

    private void handle(UUID id) throws IOException {
        var recipes = db.query("""
                SELECT id,title,description,coalesce(ingredients,''),coalesce(steps,''),fingerprint
                FROM catalog_cover_recipe WHERE id=?
                """, (rs,n)->new Recipe(id,rs.getString(2),rs.getString(3),rs.getString(4),
                rs.getString(5),rs.getString(6)),id);
        if (recipes.isEmpty()) return;
        Recipe recipe = recipes.getFirst();
        record Attempt(String candidate, String query) {}
        var rows = db.query("""
                UPDATE catalog_cover_search SET state='PROCESSING', updated_at=now(), retry_at=NULL,
                  attempts=attempts+1, reason=NULL,
                  query=CASE WHEN attempts>0 AND fingerprint=? THEN query END,
                  candidate=CASE WHEN fingerprint=? THEN candidate END,
                  reviewed=reviewed AND fingerprint=?, fingerprint=?
                WHERE recipe_id=? AND state IN ('PENDING','APPROVED','PROCESSING','RETRY')
                RETURNING candidate::text,query
                """, (rs,n)->new Attempt(rs.getString(1),rs.getString(2)),
                recipe.fingerprint(),recipe.fingerprint(),recipe.fingerprint(),recipe.fingerprint(),id);
        if (rows.isEmpty()) return;
        var attempt = rows.getFirst();
        if (attempt.candidate()!=null) {
            var selected = JSON.readValue(attempt.candidate(), CoverSources.Photo.class);
            var current = sources.refresh(selected);
            if (current==null || !selected.licenseUrl().equals(current.licenseUrl())
                    || !selected.author().equals(current.author()) || !selected.page().equals(current.page())) {
                finish(id,"FAILED","License, author or file changed",null);
                return;
            }
            try {
                publish(recipe,current);
            } catch (CoverStorage.BadPhoto e) {
                finish(id,"FAILED",e.getMessage(),null);
            }
            return;
        }
        if (recipe.ingredients().isBlank() || recipe.steps().isBlank()) {
            finish(id,"NO_MATCH","Missing ingredients or instructions",null);
            return;
        }
        var terms = Terms.restore(attempt.query());
        if (terms == null) {
            terms = vision.terms(recipe);
            db.update("UPDATE catalog_cover_search SET query=? WHERE recipe_id=?",terms.dish()+" / "+terms.specific(),id);
        }
        var candidates = sources.find(recipe.title(),terms);
        CoverSources.Photo review = null;
        String reason = candidates.isEmpty() ? "No suitable licensed file" : "No matching photo";
        for (var photo : candidates) {
            if (used(photo)) continue;
            try {
                var verdict = vision.check(recipe, photo, storage.preview(photo));
                if ("reject".equals(verdict.decision())) continue;
                if ("match".equals(verdict.decision()) && photo.rank(recipe.title(), terms)>=100) {
                    publish(recipe,photo);
                    return;
                }
                if (review==null) {
                    review=photo;
                    reason=verdict.reason();
                }
            } catch (CoverStorage.BadPhoto e) {
                reason=e.getMessage();
            }
        }
        if (review==null && candidates.isEmpty() && requests.paused("cirrus")) {
            // Wait before retrying degraded discovery. Do not retry permanently unavailable services forever.
            db.update("""
                    UPDATE catalog_cover_search SET state=CASE WHEN attempts>=3 THEN 'FAILED' ELSE 'RETRY' END,
                    updated_at=now(), retry_at=now()+interval '2 hours',reason='Search temporarily unavailable'
                    WHERE recipe_id=? AND state='PROCESSING'
                    """,id);
        } else {
            finish(id, review==null ? "NO_MATCH" : "REVIEW", reason,review);
        }
    }

    private boolean used(CoverSources.Photo photo) {
        return Boolean.TRUE.equals(db.queryForObject("""
                SELECT EXISTS(SELECT FROM catalog_cover_search WHERE state='COMPLETED' AND candidate->>'sha1'=?)
                """,Boolean.class,photo.sha1()));
    }

    private void publish(Recipe recipe, CoverSources.Photo photo) throws IOException {
        if (used(photo)) {
            finish(recipe.id(),"NO_MATCH","Photo already in use",null);
            return;
        }
        // Persist the selected revision before writing. Retrying first revalidates the license.
        db.update("UPDATE catalog_cover_search SET candidate=?::jsonb WHERE recipe_id=? AND state='PROCESSING'",
                JSON.writeValueAsString(photo),recipe.id());
        var file = storage.publish(photo);
        int updated = db.update("""
                UPDATE catalog_cover_search c SET state='COMPLETED', image_path=?, webp_bytes=?, updated_at=now(),
                    reason=NULL WHERE c.recipe_id=? AND c.state='PROCESSING' AND EXISTS (
                        SELECT FROM catalog_cover_recipe i WHERE i.id=c.recipe_id AND i.fingerprint=c.fingerprint)
                """,file.path(),file.bytes(),recipe.id());
        if (updated==0) finish(recipe.id(),"SKIPPED","Recipe changed during download",null);
        else System.out.println("WebP " + recipe.id() + " " + photo.provider() + " " + file.bytes());
    }

    private void finish(UUID id,String state,String reason,CoverSources.Photo candidate) throws IOException {
        db.update("""
                UPDATE catalog_cover_search SET state=?,reason=?,candidate=?::jsonb,updated_at=now()
                WHERE recipe_id=? AND state='PROCESSING'
                """,state,reason,candidate==null ? null : JSON.writeValueAsString(candidate),id);
    }
}
