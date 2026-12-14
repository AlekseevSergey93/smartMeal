package org.smart.meal.catalog.domain;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface IngredientRepository extends JpaRepository<Ingredient, UUID> {

    Optional<Ingredient> findByCode(String code);

    List<Ingredient> findByCodeIn(Collection<String> codes);

    /** Ingredients whose nutrients should be fetched from FDC. */
    @Query("""
            select i from Ingredient i
            where i.nutrients.kcal is null
              and (i.nutrientSource is null or i.nutrientSource <> org.smart.meal.catalog.domain.NutrientSource.MANUAL)
            order by i.code
            """)
    List<Ingredient> findWithoutNutrients();

    /**
     * Ids of ingredients whose code, name (any locale) or alias matches {@code :pattern} (ILIKE, backslash
     * escapes {@code %} and {@code _}). Each branch is served by its own trigram index (V5 migration).
     */
    String MATCHING_IDS_SQL = """
            SELECT id FROM ingredient WHERE code ILIKE :pattern ESCAPE '\\'
            UNION SELECT ingredient_id FROM ingredient_i18n WHERE name ILIKE :pattern ESCAPE '\\'
            UNION SELECT ingredient_id FROM ingredient_alias WHERE alias ILIKE :pattern ESCAPE '\\'
            """;

    String SEARCH_SQL = "SELECT i.* FROM ingredient i WHERE i.id IN (" + MATCHING_IDS_SQL + ") ORDER BY i.code";

    String SEARCH_COUNT_SQL = "SELECT count(*) FROM ingredient i WHERE i.id IN (" + MATCHING_IDS_SQL + ")";

    /** Ingredients matching the pattern (see {@link #MATCHING_IDS_SQL}), ordered by code. */
    @Query(value = SEARCH_SQL, countQuery = SEARCH_COUNT_SQL, nativeQuery = true)
    Page<Ingredient> search(String pattern, Pageable pageable);
}
