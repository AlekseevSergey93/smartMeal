package org.smart.meal.pricing.matching;

import org.junit.jupiter.api.Test;
import org.smart.meal.TestcontainersConfiguration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** Real store names, departments and brands. Labels are never passed to the matcher. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class ProductMatchingBenchmarkTest {

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ProductEnrichmentService enrichment;

    @Test
    void precisionAndRecallOnReviewedProducts() throws Exception {
        List<String[]> examples = new ClassPathResource("pricing/product-matching.tsv")
                .getContentAsString(StandardCharsets.UTF_8).lines().skip(1).map(s -> s.split("\\t", -1)).toList();
        assertThat(examples).hasSizeBetween(200, 300).allSatisfy(row -> assertThat(row).hasSize(5));
        assertThat(examples).extracting(row -> row[2]).doesNotHaveDuplicates();
        Set<String> codes = new HashSet<>(jdbc.queryForList("SELECT code FROM ingredient", String.class));
        assertThat(codes).containsAll(ReviewedProducts.codes());
        Map<String, UUID> stores = jdbc.query("SELECT code, id FROM store", (rs, i) ->
                Map.entry(rs.getString(1), rs.getObject(2, UUID.class))).stream()
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        int positives = 0;
        Set<UUID> storeIds = new HashSet<>();
        List<Object[]> rows = new ArrayList<>();
        for (String[] row : examples) {
            if (!Set.of("PET", "NONFOOD", "NONE").contains(row[0])) {
                assertThat(codes).contains(row[0]);
                positives++;
            }
            assertThat(stores).containsKey(row[1]);
            storeIds.add(stores.get(row[1]));
            rows.add(new Object[]{UUID.randomUUID(), stores.get(row[1]), "benchmark-" + rows.size(),
                    row[2], row[3].isBlank() ? null : row[3], row[4]});
        }
        assertThat(storeIds).hasSizeGreaterThanOrEqualTo(10);
        jdbc.batchUpdate("""
                INSERT INTO store_product (id, store_id, external_id, name_original, brand, category,
                                           regular_price, is_deleted, first_seen_at, last_seen_at)
                VALUES (?, ?, ?, ?, ?, ?, 1, FALSE, now(), now())
                """, rows);
        storeIds.forEach(enrichment::enrich);
        List<String> errors = new ArrayList<>();
        int auto = 0;
        for (Map<String, Object> match : jdbc.queryForList("""
                SELECT p.external_id, i.code FROM store_product p LEFT JOIN ingredient i ON i.id = p.ingredient_id
                WHERE p.external_id LIKE 'benchmark-%' AND p.match_status = 'AUTO'
                """)) {
            int index = Integer.parseInt(match.get("external_id").toString().substring("benchmark-".length()));
            String[] example = examples.get(index);
            assertThat(example[0]).as(example[2]).isNotIn("PET", "NONFOOD");
            auto++;
            if (!example[0].equals(match.get("code"))) {
                errors.add(example[2] + " -> " + match.get("code") + " (expected " + example[0] + ")");
            }
        }
        int correct = auto - errors.size();
        double precision = (double) correct / Math.max(1, auto);
        double recall = (double) correct / positives;
        System.out.printf("products=%d positives=%d AUTO=%d correct=%d precision=%.4f recall=%.4f errors=%s%n",
                examples.size(), positives, auto, correct, precision, recall, errors);
        assertThat(precision).as("wrong AUTO decisions: %s", errors).isGreaterThanOrEqualTo(0.97);
        assertThat(recall).isGreaterThanOrEqualTo(0.90);
    }
}
