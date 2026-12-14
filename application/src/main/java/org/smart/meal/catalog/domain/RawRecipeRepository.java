package org.smart.meal.catalog.domain;

import org.smart.meal.catalog.RecipeSource;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface RawRecipeRepository extends JpaRepository<RawRecipe, UUID> {

    Optional<RawRecipe> findByUrl(String url);

    /** URLs that must not be downloaded again (everything except failed downloads). */
    @Query("select r.url from RawRecipe r where r.source = :source and r.status <> org.smart.meal.catalog.domain.RawRecipe.Status.FETCH_FAILED")
    Set<String> findDoneUrls(RecipeSource source);

    @Query("select r.id from RawRecipe r where r.status in :statuses order by r.fetchedAt")
    List<UUID> findIdsByStatusIn(Collection<RawRecipe.Status> statuses);
}
