package org.smart.meal.shopping.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ShoppingListRepository extends JpaRepository<ShoppingList, UUID> {

    boolean existsByMealPlanId(UUID mealPlanId);

    Optional<ShoppingList> findByIdAndUserId(UUID id, UUID userId);

    List<ShoppingList> findByUserIdOrderByCreatedAtDesc(UUID userId);

    List<ShoppingList> findByUserIdAndMealPlanId(UUID userId, UUID mealPlanId);
}
