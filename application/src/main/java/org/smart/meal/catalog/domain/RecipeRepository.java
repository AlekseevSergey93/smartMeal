package org.smart.meal.catalog.domain;

import org.smart.meal.catalog.RecipeSource;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RecipeRepository extends JpaRepository<Recipe, UUID>, JpaSpecificationExecutor<Recipe> {

    Optional<Recipe> findBySourceUrl(String sourceUrl);

    @Query("select r.sourceUrl from Recipe r where r.source = :source")
    List<String> findSourceUrls(RecipeSource source);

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
            select r.id from Recipe r where r.source = :source and (
                (:main = true and r.imagePath is null and r.sourceImageUrl is not null
                    and r.sourceImageUrl not like '%/no_img.jpg')
                or (:steps = true and exists (select s.id from RecipeStep s where s.recipe = r
                    and s.sourceImageUrl is not null and s.imagePath is null)))
            order by r.createdAt, r.id
            """)
    List<UUID> findIdsWithMissingImages(RecipeSource source, boolean main, boolean steps, Pageable pageable);

    @Query("""
            select r.imagePath from Recipe r where r.source = :source
                and r.sourceImageUrl = :url and r.imagePath is not null
            """)
    List<String> findStoredCovers(RecipeSource source, String url);
}
