package org.smart.meal;

import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Inserts catalog recipes directly (bypassing the import) for planning tests. */
public final class TestRecipes {

    private final JdbcTemplate jdbc;

    public TestRecipes(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Builder recipe(String category, double kcal) {
        return new Builder(category, kcal);
    }

    public UUID ingredientId(String code) {
        return jdbc.queryForObject("SELECT id FROM ingredient WHERE code = ?", UUID.class, code);
    }

    public final class Builder {

        private final String category;
        private final double kcal;
        private String cuisine = "GREEK";
        private String status = "ACTIVE";
        private BigDecimal availability;
        private UUID duplicateOf;
        private double proteinShare = 0.24;
        private double fatShare = 0.30;
        private List<String> ingredientCodes = List.of();
        private List<String> allergens = List.of();

        private Builder(String category, double kcal) {
            this.category = category;
            this.kcal = kcal;
        }

        public Builder cuisine(String cuisine) {
            this.cuisine = cuisine;
            return this;
        }

        public Builder status(String status) {
            this.status = status;
            return this;
        }

        public Builder availability(String availability) {
            this.availability = new BigDecimal(availability);
            return this;
        }

        public Builder duplicateOf(UUID canonical) {
            this.duplicateOf = canonical;
            return this;
        }

        public Builder shares(double protein, double fat) {
            this.proteinShare = protein;
            this.fatShare = fat;
            return this;
        }

        public Builder ingredients(String... codes) {
            this.ingredientCodes = List.of(codes);
            return this;
        }

        public Builder allergens(String... allergens) {
            this.allergens = List.of(allergens);
            return this;
        }

        public UUID insert() {
            UUID id = UUID.randomUUID();
            Timestamp now = Timestamp.from(Instant.now());
            jdbc.update("""
                            INSERT INTO recipe (id, code, cuisine_code, meal_category, servings, source, source_url,
                                                source_locale, kcal_portion, protein_portion, fat_portion, carbs_portion,
                                                fiber_portion, availability_score, duplicate_of, status, created_at,
                                                updated_at)
                            VALUES (?, ?, ?, ?, 2, 'EDA_RU', ?, 'en', ?, ?, ?, ?, 3, ?, ?, ?, ?, ?)
                            """,
                    id, "test_" + id, cuisine, category, "https://example.com/" + id,
                    round(kcal), round(kcal * proteinShare / 4), round(kcal * fatShare / 9),
                    round(kcal * (1 - proteinShare - fatShare) / 4), availability, duplicateOf, status, now, now);
            jdbc.update("INSERT INTO recipe_i18n (recipe_id, locale, title) VALUES (?, 'en', ?)",
                    id, "Test " + category.toLowerCase() + " " + Math.round(kcal));
            int position = 0;
            for (String code : ingredientCodes) {
                jdbc.update("""
                        INSERT INTO recipe_ingredient (recipe_id, position, ingredient_id, name, grams_per_portion,
                                                       original_text)
                        VALUES (?, ?, (SELECT id FROM ingredient WHERE code = ?), ?, 100, ?)
                        """, id, position++, code, code, code);
            }
            for (String allergen : allergens) {
                jdbc.update("INSERT INTO recipe_allergen (recipe_id, allergen) VALUES (?, ?)", id, allergen);
            }
            return id;
        }

        private static BigDecimal round(double value) {
            return BigDecimal.valueOf(value).setScale(2, java.math.RoundingMode.HALF_UP);
        }
    }
}
