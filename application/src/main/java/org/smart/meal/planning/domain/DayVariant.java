package org.smart.meal.planning.domain;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.smart.meal.planning.MealSlot;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** One menu of a day (table {@code meal_plan_variant}); totals are denormalized from the meals. */
@Getter
@Entity
@Table(name = "meal_plan_variant")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DayVariant {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "plan_id", nullable = false, updatable = false)
    private MealPlan plan;

    @Column(name = "day_no", nullable = false, updatable = false)
    private int dayNo;

    @Column(name = "variant_no", nullable = false, updatable = false)
    private int variantNo;

    @Column(nullable = false, updatable = false)
    private boolean manual;

    @Column(name = "total_kcal", nullable = false)
    private BigDecimal totalKcal = BigDecimal.ZERO;

    @Column(name = "total_protein", nullable = false)
    private BigDecimal totalProtein = BigDecimal.ZERO;

    @Column(name = "total_fat", nullable = false)
    private BigDecimal totalFat = BigDecimal.ZERO;

    @Column(name = "total_carbs", nullable = false)
    private BigDecimal totalCarbs = BigDecimal.ZERO;

    @Column(name = "est_cost_eur")
    private BigDecimal estCostEur;

    private BigDecimal score;

    @Column(nullable = false)
    private boolean selected;

    @OneToMany(mappedBy = "variant", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("mealNo")
    private List<PlannedMeal> meals = new ArrayList<>();

    DayVariant(MealPlan plan, int dayNo, int variantNo, boolean manual, boolean selected) {
        this.id = UUID.randomUUID();
        this.plan = plan;
        this.dayNo = dayNo;
        this.variantNo = variantNo;
        this.manual = manual;
        this.selected = selected;
    }

    public Optional<PlannedMeal> meal(int mealNo) {
        return meals.stream().filter(m -> m.getMealNo() == mealNo).findFirst();
    }

    /** Puts the recipe into the position, replacing the previous one. */
    public void setMeal(int mealNo, MealSlot slot, UUID recipeId, BigDecimal portionMultiplier) {
        plan.ensureDraft();
        Optional<PlannedMeal> existing = meal(mealNo);
        if (existing.isPresent()) {
            existing.get().replace(recipeId, portionMultiplier);
        } else {
            meals.add(new PlannedMeal(this, mealNo, slot, recipeId, portionMultiplier));
            meals.sort((a, b) -> Integer.compare(a.getMealNo(), b.getMealNo()));
        }
        plan.touch();
    }

    public void removeMeal(int mealNo) {
        plan.ensureDraft();
        meals.removeIf(m -> m.getMealNo() == mealNo);
        plan.touch();
    }

    public void applyTotals(BigDecimal kcal, BigDecimal protein, BigDecimal fat, BigDecimal carbs,
                            BigDecimal estCostEur, BigDecimal score) {
        this.totalKcal = kcal;
        this.totalProtein = protein;
        this.totalFat = fat;
        this.totalCarbs = carbs;
        this.estCostEur = estCostEur;
        this.score = score;
    }

    /** Second step of a selection change, after {@link MealPlan#unselectDay} has been flushed. */
    public void select() {
        plan.ensureDraft();
        selected = true;
        plan.touch();
    }

    void unselect() {
        selected = false;
    }
}
