package org.smart.meal.identity.domain;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import lombok.Getter;
import org.smart.meal.catalog.Cuisine;
import org.smart.meal.identity.WineTier;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Menu and shopping preferences of a user. Empty cuisines = any cuisine. */
@Getter
@Entity
@Table(name = "user_preference")
public class UserPreference {

    public static final int DEFAULT_MEALS_PER_DAY = 3;
    public static final int DEFAULT_MAX_STORES = 2;
    public static final BigDecimal DEFAULT_VISIT_PENALTY_EUR = new BigDecimal("3.00");

    @Id
    @Column(name = "user_id")
    private UUID userId;

    @ElementCollection
    @CollectionTable(name = "user_preference_cuisine", joinColumns = @JoinColumn(name = "user_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "cuisine_code", nullable = false)
    private Set<Cuisine> cuisines = new HashSet<>();

    @Column(name = "meals_per_day", nullable = false)
    private int mealsPerDay;

    @Column(name = "max_stores", nullable = false)
    private int maxStores;

    @Column(name = "visit_penalty_eur", nullable = false)
    private BigDecimal visitPenaltyEur;

    @Enumerated(EnumType.STRING)
    @Column(name = "wine_tier", nullable = false)
    private WineTier wineTier = WineTier.STANDARD;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    protected UserPreference() {
    }

    /** Preferences with default values (not persisted until saved). */
    public static UserPreference defaults(UUID userId) {
        UserPreference preference = new UserPreference();
        preference.userId = Objects.requireNonNull(userId, "userId");
        preference.update(Set.of(), DEFAULT_MEALS_PER_DAY, DEFAULT_MAX_STORES, DEFAULT_VISIT_PENALTY_EUR);
        return preference;
    }

    public void preferWine(WineTier tier) {
        this.wineTier = Objects.requireNonNull(tier);
    }

    public void update(Collection<Cuisine> cuisines, int mealsPerDay, int maxStores, BigDecimal visitPenaltyEur) {
        this.cuisines.clear();
        this.cuisines.addAll(cuisines);
        this.mealsPerDay = mealsPerDay;
        this.maxStores = maxStores;
        this.visitPenaltyEur = Objects.requireNonNull(visitPenaltyEur, "visitPenaltyEur");
        this.updatedAt = OffsetDateTime.now();
    }
}
