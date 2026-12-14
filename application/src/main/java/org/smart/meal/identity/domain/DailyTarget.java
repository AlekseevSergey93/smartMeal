package org.smart.meal.identity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import org.smart.meal.nutrition.NutritionTarget;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

/**
 * Daily nutrition target of a user: calculated from the profile, or set manually.
 * A manual target is not recalculated when the profile changes.
 */
@Getter
@Entity
@Table(name = "daily_target")
public class DailyTarget {

    @Id
    @Column(name = "user_id")
    private UUID userId;

    @Column(nullable = false)
    private int kcal;

    @Column(nullable = false)
    private BigDecimal protein;

    @Column(nullable = false)
    private BigDecimal fat;

    @Column(nullable = false)
    private BigDecimal carbs;

    @Column(name = "is_manual", nullable = false)
    private boolean manual;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    protected DailyTarget() {
    }

    private DailyTarget(UUID userId, NutritionTarget target, boolean manual) {
        this.userId = Objects.requireNonNull(userId, "userId");
        set(target, manual);
    }

    public static DailyTarget calculated(UUID userId, NutritionTarget target) {
        return new DailyTarget(userId, target, false);
    }

    public static DailyTarget manual(UUID userId, NutritionTarget target) {
        return new DailyTarget(userId, target, true);
    }

    /** Applies a calculated target; has no effect on a manual target. */
    public void applyCalculated(NutritionTarget target) {
        if (!manual) {
            set(target, false);
        }
    }

    public void override(NutritionTarget target) {
        set(target, true);
    }

    /** Drops the manual override and returns to the calculated target. */
    public void resetTo(NutritionTarget calculated) {
        set(calculated, false);
    }

    public NutritionTarget toNutritionTarget() {
        return new NutritionTarget(kcal, protein, fat, carbs);
    }

    private void set(NutritionTarget target, boolean manual) {
        this.kcal = target.kcal();
        this.protein = target.protein();
        this.fat = target.fat();
        this.carbs = target.carbs();
        this.manual = manual;
        this.updatedAt = OffsetDateTime.now();
    }
}
