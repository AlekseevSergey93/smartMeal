package org.smart.meal.pricing.domain;

import org.smart.meal.pricing.MatchStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.UUID;

public interface StoreProductRepository extends JpaRepository<StoreProduct, UUID> {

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
