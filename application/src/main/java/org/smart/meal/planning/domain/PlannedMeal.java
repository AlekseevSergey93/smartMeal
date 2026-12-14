package org.smart.meal.planning.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.smart.meal.planning.MealSlot;

import java.math.BigDecimal;
import java.util.UUID;

/** Recipe in a meal position of a day variant, with the portion multiplier. */
@Getter
@Entity
@Table(name = "planned_meal")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PlannedMeal {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "variant_id", nullable = false, updatable = false)
    private DayVariant variant;

    @Column(name = "meal_no", nullable = false, updatable = false)
    private int mealNo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private MealSlot slot;

    @Column(name = "recipe_id", nullable = false)
    private UUID recipeId;

    @Column(name = "portion_multiplier", nullable = false)
    private BigDecimal portionMultiplier;

    PlannedMeal(DayVariant variant, int mealNo, MealSlot slot, UUID recipeId, BigDecimal portionMultiplier) {
        this.id = UUID.randomUUID();
        this.variant = variant;
        this.mealNo = mealNo;
        this.slot = slot;
        this.recipeId = recipeId;
        this.portionMultiplier = portionMultiplier;
    }

    void replace(UUID recipeId, BigDecimal portionMultiplier) {
        this.recipeId = recipeId;
        this.portionMultiplier = portionMultiplier;
    }
}
