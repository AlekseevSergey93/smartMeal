package org.smart.meal.planning.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MealPlanRepository extends JpaRepository<MealPlan, UUID> {

    Optional<MealPlan> findByIdAndUserId(UUID id, UUID userId);

    List<MealPlan> findByUserIdOrderByCreatedAtDesc(UUID userId);

    /**
     * Recipes of the selected variants of the user's confirmed plans that start within the range
     * (callers widen the range by the longest plan so plans starting earlier are covered).
     */
    @Query("""
            select new org.smart.meal.planning.domain.RecipeUse(m.recipeId, p.startDate, v.dayNo)
            from MealPlan p join p.variants v join v.meals m
            where p.userId = :userId
              and p.status = org.smart.meal.planning.MealPlanStatus.CONFIRMED
              and v.selected = true
              and p.startDate between :from and :to
            """)
    List<RecipeUse> findConfirmedUses(UUID userId, LocalDate from, LocalDate to);
}
