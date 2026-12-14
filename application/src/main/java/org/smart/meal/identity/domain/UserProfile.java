package org.smart.meal.identity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import org.smart.meal.nutrition.ActivityLevel;
import org.smart.meal.nutrition.BodyProfile;
import org.smart.meal.nutrition.Goal;
import org.smart.meal.nutrition.Sex;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.Period;
import java.util.Objects;
import java.util.UUID;

/** Body parameters and goal of a user: input of the daily target calculation. */
@Getter
@Entity
@Table(name = "user_profile")
public class UserProfile {

    @Id
    @Column(name = "user_id")
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Sex sex;

    @Column(name = "birth_date", nullable = false)
    private LocalDate birthDate;

    @Column(name = "height_cm", nullable = false)
    private BigDecimal heightCm;

    @Column(name = "weight_kg", nullable = false)
    private BigDecimal weightKg;

    @Enumerated(EnumType.STRING)
    @Column(name = "activity_level", nullable = false)
    private ActivityLevel activityLevel;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Goal goal;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    protected UserProfile() {
    }

    public UserProfile(UUID userId) {
        this.userId = Objects.requireNonNull(userId, "userId");
    }

    public void update(Sex sex, LocalDate birthDate, BigDecimal heightCm, BigDecimal weightKg,
                       ActivityLevel activityLevel, Goal goal) {
        this.sex = Objects.requireNonNull(sex, "sex");
        this.birthDate = Objects.requireNonNull(birthDate, "birthDate");
        this.heightCm = Objects.requireNonNull(heightCm, "heightCm");
        this.weightKg = Objects.requireNonNull(weightKg, "weightKg");
        this.activityLevel = Objects.requireNonNull(activityLevel, "activityLevel");
        this.goal = Objects.requireNonNull(goal, "goal");
        this.updatedAt = OffsetDateTime.now();
    }

    /** Full years on the given date. */
    public int ageAt(LocalDate date) {
        return Period.between(birthDate, date).getYears();
    }

    public BodyProfile toBodyProfile(LocalDate today) {
        return new BodyProfile(sex, ageAt(today), heightCm, weightKg, activityLevel, goal);
    }
}
