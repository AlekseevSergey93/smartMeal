package org.smart.meal.catalog.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface RecipeDuplicateCandidateRepository extends JpaRepository<RecipeDuplicateCandidate, UUID> {

    boolean existsByRecipeIdAndCandidateId(UUID recipeId, UUID candidateId);
}
