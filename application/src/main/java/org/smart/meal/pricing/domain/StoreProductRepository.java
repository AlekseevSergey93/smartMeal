package org.smart.meal.pricing.domain;

import org.smart.meal.pricing.MatchStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.UUID;

public interface StoreProductRepository extends JpaRepository<StoreProduct, UUID> {

    /** Rank before pagination. Only the small usage histogram crosses the catalog module boundary. */
    @Query(nativeQuery = true, value = """
            SELECT p.* FROM store_product p JOIN store s ON s.id = p.store_id
            LEFT JOIN unnest(:ingredientIds, :recipeCounts) AS r(ingredient_id, recipe_count)
                   ON r.ingredient_id = p.ingredient_id
            WHERE p.match_status = 'PENDING' AND NOT p.is_deleted AND s.enabled
            ORDER BY r.recipe_count DESC NULLS LAST, p.match_confidence DESC NULLS LAST, p.name_original, p.id
            """, countQuery = """
            SELECT count(*) FROM store_product p JOIN store s ON s.id = p.store_id
            WHERE p.match_status = 'PENDING' AND NOT p.is_deleted AND s.enabled
            """)
    Page<StoreProduct> findPending(UUID[] ingredientIds, Long[] recipeCounts, Pageable pageable);

    /**
     * Products on sale in the given match state: suggested matches first, the most confident first
     * (explicit query: derived queries cannot order NULLs last).
     */
    @EntityGraph(attributePaths = "store")
    @Query(value = """
            select p from StoreProduct p
            where p.matchStatus = :status and p.deleted = false and p.store.enabled = true
            order by p.matchConfidence desc nulls last, p.nameOriginal, p.id""",
            countQuery = "select count(p) from StoreProduct p where p.matchStatus = :status and p.deleted = false and p.store.enabled = true")
    Page<StoreProduct> findForModeration(MatchStatus status, Pageable pageable);
}
