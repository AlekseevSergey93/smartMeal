package org.smart.meal.catalog.dedup;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.smart.meal.catalog.MealCategory;
import org.smart.meal.catalog.domain.RecipeDuplicateCandidate;
import org.smart.meal.catalog.domain.RecipeDuplicateCandidateRepository;
import org.smart.meal.i18n.AppLocale;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Runs duplicate detection over recipes that are not hidden and not yet linked, stores
 * {@code duplicate_of} links and borderline pairs for manual review. Data is loaded with plain SQL
 * projections: dedup needs only a few columns of every recipe.
 */
@Component
public class RecipeDeduplicator {

    private static final Logger log = LoggerFactory.getLogger(RecipeDeduplicator.class);

    private final JdbcTemplate jdbc;
    private final RecipeDuplicateCandidateRepository candidates;
    private final DuplicateDetector detector;
    private final TransactionTemplate transactions;

    public RecipeDeduplicator(JdbcTemplate jdbc, RecipeDuplicateCandidateRepository candidates,
                              DedupProperties properties, TransactionTemplate transactions) {
        this.jdbc = jdbc;
        this.candidates = candidates;
        this.detector = new DuplicateDetector(properties);
        this.transactions = transactions;
    }

    public Report deduplicate() {
        List<DuplicateDetector.Item> items = loadItems();
        Set<String> staples = Set.copyOf(jdbc.queryForList("SELECT code FROM ingredient WHERE is_staple", String.class));
        DuplicateDetector.Result result = detector.detect(items, staples);

        int newReviewPairs = transactions.execute(tx -> {
            for (DuplicateDetector.DuplicateLink link : result.duplicates()) {
                jdbc.update("UPDATE recipe SET duplicate_of = ?, updated_at = ? WHERE id = ?",
                        link.canonicalId(), OffsetDateTime.now(), link.duplicateId());
            }
            int added = 0;
            for (DuplicateDetector.ReviewPair pair : result.review()) {
                RecipeDuplicateCandidate candidate = new RecipeDuplicateCandidate(
                        pair.first(), pair.second(), pair.titleSimilarity(), pair.ingredientSimilarity());
                if (!candidates.existsByRecipeIdAndCandidateId(candidate.getRecipeId(), candidate.getCandidateId())) {
                    candidates.save(candidate);
                    added++;
                }
            }
            return added;
        });
        Report report = new Report(items.size(), result.duplicates().size(), newReviewPairs);
        log.info("Deduplication finished: {}", report);
        return report;
    }

    private List<DuplicateDetector.Item> loadItems() {
        Map<UUID, Row> rows = new HashMap<>();
        jdbc.query("""
                SELECT r.id, r.meal_category, r.source_locale, r.created_at,
                       (CASE WHEN r.source_image_url IS NOT NULL THEN 2 ELSE 0 END)
                     + (CASE WHEN r.source_kcal IS NOT NULL THEN 2 ELSE 0 END)
                     + (SELECT count(*) FROM recipe_step s WHERE s.recipe_id = r.id AND s.source_image_url IS NOT NULL)
                       AS completeness
                FROM recipe r
                WHERE r.duplicate_of IS NULL AND r.status <> 'HIDDEN'
                """, rs -> {
            UUID id = rs.getObject("id", UUID.class);
            String category = rs.getString("meal_category");
            rows.put(id, new Row(id, category == null ? null : MealCategory.valueOf(category),
                    AppLocale.fromCode(rs.getString("source_locale")), rs.getObject("created_at", OffsetDateTime.class),
                    rs.getInt("completeness")));
        });
        if (rows.isEmpty()) {
            return List.of();
        }
        jdbc.query("""
                SELECT t.recipe_id, t.locale, t.title FROM recipe_i18n t
                JOIN recipe r ON r.id = t.recipe_id
                WHERE r.duplicate_of IS NULL AND r.status <> 'HIDDEN'
                """, rs -> {
            Row row = rows.get(rs.getObject("recipe_id", UUID.class));
            if (row != null) {
                row.titles.put(AppLocale.fromCode(rs.getString("locale")), rs.getString("title"));
            }
        });
        // Prefer meat/fish, then weight. Equal weights must pick the same code after a restore
        // or a reordering of the ingredient lines, otherwise the comparison blocks change.
        jdbc.query("""
                SELECT ri.recipe_id, i.code, i.category, ri.grams_per_portion
                FROM recipe_ingredient ri
                JOIN ingredient i ON i.id = ri.ingredient_id
                JOIN recipe r ON r.id = ri.recipe_id
                WHERE r.duplicate_of IS NULL AND r.status <> 'HIDDEN'
                ORDER BY ri.recipe_id,
                         CASE WHEN i.category IN ('MEAT', 'FISH') THEN 0 ELSE 1 END,
                         ri.grams_per_portion DESC NULLS LAST, i.code
                """, rs -> {
            Row row = rows.get(rs.getObject("recipe_id", UUID.class));
            if (row != null) {
                String code = rs.getString("code");
                row.codes.add(code);
                if (row.mainIngredient == null) {
                    row.mainIngredient = code;
                }
            }
        });
        List<DuplicateDetector.Item> items = new ArrayList<>(rows.size());
        rows.values().forEach(r -> items.add(new DuplicateDetector.Item(
                r.id, r.category, r.sourceLocale, r.titles, r.codes, r.mainIngredient, r.completeness, r.createdAt)));
        return items;
    }

    private static final class Row {
        final UUID id;
        final MealCategory category;
        final AppLocale sourceLocale;
        final OffsetDateTime createdAt;
        final int completeness;
        final Map<AppLocale, String> titles = new EnumMap<>(AppLocale.class);
        final Set<String> codes = new HashSet<>();
        String mainIngredient;

        Row(UUID id, MealCategory category, AppLocale sourceLocale, OffsetDateTime createdAt, int completeness) {
            this.id = id;
            this.category = category;
            this.sourceLocale = sourceLocale;
            this.createdAt = createdAt;
            this.completeness = completeness;
        }
    }

    public record Report(int recipesCompared, int duplicatesLinked, int newReviewPairs) {
    }
}
