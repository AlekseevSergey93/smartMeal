package org.smart.meal.planning.domain;

import jakarta.persistence.CascadeType;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.smart.meal.catalog.Cuisine;
import org.smart.meal.nutrition.NutritionTarget;
import org.smart.meal.planning.MealPlanStateException;
import org.smart.meal.planning.MealPlanStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Meal plan aggregate: generation parameters and the day variants. Every change goes through the
 * aggregate and touches {@code updated_at}, so concurrent changes of one plan fail on {@code version}.
 */
@Getter
@Entity
@Table(name = "meal_plan")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MealPlan {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "start_date", nullable = false, updatable = false)
    private LocalDate startDate;

    @Column(nullable = false, updatable = false)
    private int days;

    @Column(name = "meals_per_day", nullable = false, updatable = false)
    private int mealsPerDay;

    @Column(name = "kcal_target", nullable = false, updatable = false)
    private int kcalTarget;

    @Column(name = "protein_target", nullable = false, updatable = false)
    private BigDecimal proteinTarget;

    @Column(name = "fat_target", nullable = false, updatable = false)
    private BigDecimal fatTarget;

    @Column(name = "carbs_target", nullable = false, updatable = false)
    private BigDecimal carbsTarget;

    @Column(name = "budget_eur", updatable = false)
    private BigDecimal budgetEur;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private MealPlanStatus status;

    @Version
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @Column(name = "confirmed_at")
    private OffsetDateTime confirmedAt;

    @ElementCollection
    @CollectionTable(name = "meal_plan_cuisine", joinColumns = @JoinColumn(name = "plan_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "cuisine_code")
    private Set<Cuisine> cuisines = EnumSet.noneOf(Cuisine.class);

    @OneToMany(mappedBy = "plan", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("dayNo, variantNo")
    private List<DayVariant> variants = new ArrayList<>();

    public static MealPlan draft(UUID userId, LocalDate startDate, int days, int mealsPerDay, NutritionTarget target,
                                 BigDecimal budgetEur, Set<Cuisine> cuisines) {
        MealPlan plan = new MealPlan();
        plan.id = UUID.randomUUID();
        plan.userId = userId;
        plan.startDate = startDate;
        plan.days = days;
        plan.mealsPerDay = mealsPerDay;
        plan.kcalTarget = target.kcal();
        plan.proteinTarget = target.protein();
        plan.fatTarget = target.fat();
        plan.carbsTarget = target.carbs();
        plan.budgetEur = budgetEur;
        plan.cuisines = cuisines.isEmpty() ? EnumSet.noneOf(Cuisine.class) : EnumSet.copyOf(cuisines);
        plan.status = MealPlanStatus.DRAFT;
        plan.createdAt = OffsetDateTime.now();
        plan.updatedAt = plan.createdAt;
        return plan;
    }

    public NutritionTarget target() {
        return new NutritionTarget(kcalTarget, proteinTarget, fatTarget, carbsTarget);
    }

    public LocalDate date(int dayNo) {
        return startDate.plusDays(dayNo - 1L);
    }

    /** Adds a variant with the next number of the day. The first variant of a day is selected. */
    public DayVariant addVariant(int dayNo, boolean manual) {
        ensureDraft();
        checkDay(dayNo);
        int variantNo = variantsOf(dayNo).stream().mapToInt(DayVariant::getVariantNo).max().orElse(0) + 1;
        DayVariant variant = new DayVariant(this, dayNo, variantNo, manual, variantNo == 1);
        variants.add(variant);
        touch();
        return variant;
    }

    public List<DayVariant> variantsOf(int dayNo) {
        return variants.stream().filter(v -> v.getDayNo() == dayNo)
                .sorted(Comparator.comparingInt(DayVariant::getVariantNo)).toList();
    }

    public Optional<DayVariant> variant(int dayNo, int variantNo) {
        return variants.stream().filter(v -> v.getDayNo() == dayNo && v.getVariantNo() == variantNo).findFirst();
    }

    public Optional<DayVariant> selectedVariant(int dayNo) {
        return variants.stream().filter(v -> v.getDayNo() == dayNo && v.isSelected()).findFirst();
    }

    /**
     * Clears the selection of the day. Selection is a two-step change ({@link #unselectDay}, flush,
     * {@link DayVariant#select()}), because the unique index "one selected variant per day" is checked
     * per statement and the update order inside one flush is not guaranteed.
     */
    public void unselectDay(int dayNo) {
        ensureDraft();
        checkDay(dayNo);
        variantsOf(dayNo).forEach(DayVariant::unselect);
        touch();
    }

    public void confirm() {
        ensureDraft();
        for (int dayNo = 1; dayNo <= days; dayNo++) {
            DayVariant selected = selectedVariant(dayNo).orElseThrow(() ->
                    new MealPlanStateException("No variant is selected for every day"));
            if (selected.getMeals().size() != mealsPerDay) {
                throw new MealPlanStateException("Day " + selected.getDayNo() + " has empty meals");
            }
        }
        status = MealPlanStatus.CONFIRMED;
        confirmedAt = OffsetDateTime.now();
        touch();
    }

    public void ensureDraft() {
        if (status != MealPlanStatus.DRAFT) {
            throw new MealPlanStateException("Meal plan " + id + " is " + status + " and cannot be changed");
        }
    }

    public void touch() {
        updatedAt = OffsetDateTime.now();
    }

    private void checkDay(int dayNo) {
        if (dayNo < 1 || dayNo > days) {
            throw new IllegalArgumentException("Day " + dayNo + " is outside the plan");
        }
    }
}
