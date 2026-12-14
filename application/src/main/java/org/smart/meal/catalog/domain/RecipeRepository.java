package org.smart.meal.catalog.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RecipeRepository extends JpaRepository<Recipe, UUID>, JpaSpecificationExecutor<Recipe> {

    Optional<Recipe> findBySourceUrl(String sourceUrl);

    @Query("select r.id from Recipe r order by r.createdAt, r.id")
    List<UUID> findAllIds();

    /** Recipes taking part in deduplication: not hidden and not yet linked to a canonical recipe. */
    @Query("""
            select r from Recipe r
            where r.duplicateOf is null and r.status <> org.smart.meal.catalog.RecipeStatus.HIDDEN
            order by r.createdAt, r.id
            """)
    List<Recipe> findDedupCandidates();

    @Query("""
            select distinct r.id from Recipe r left join r.steps s
            where (r.sourceImageUrl is not null and r.imagePath is null)
               or (s.sourceImageUrl is not null and s.imagePath is null)
            """)
    List<UUID> findIdsWithMissingImages();
}
