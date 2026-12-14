package org.smart.meal.identity.domain;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import lombok.Getter;
import org.smart.meal.catalog.Allergen;
import org.smart.meal.catalog.IngredientCategory;
import org.smart.meal.i18n.AppLocale;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Getter
@Entity
@Table(name = "users")
public class User {

    @Id
    private UUID id;

    @Column(nullable = false)
    private String email;

    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    /** Preferred language of the UI and data. */
    @Convert(converter = AppLocaleConverter.class)
    @Column(nullable = false)
    private AppLocale locale;

    @ElementCollection
    @CollectionTable(name = "user_allergy", joinColumns = @JoinColumn(name = "user_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "allergen", nullable = false)
    private Set<Allergen> allergies = new HashSet<>();

    /** Canonical ingredients (catalog ids) never used in the user's menu. */
    @ElementCollection
    @CollectionTable(name = "user_excluded_ingredient", joinColumns = @JoinColumn(name = "user_id"))
    @Column(name = "ingredient_id", nullable = false)
    private Set<UUID> excludedIngredientIds = new HashSet<>();

    /** Whole ingredient groups (e.g. all meat) never used in the user's menu. */
    @ElementCollection
    @CollectionTable(name = "user_excluded_ingredient_category", joinColumns = @JoinColumn(name = "user_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false)
    private Set<IngredientCategory> excludedIngredientCategories = new HashSet<>();

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    protected User() {
    }

    public User(String email, String passwordHash, AppLocale locale) {
        this.id = UUID.randomUUID();
        this.email = email;
        this.passwordHash = passwordHash;
        this.locale = Objects.requireNonNull(locale, "locale");
        this.createdAt = OffsetDateTime.now();
        this.updatedAt = this.createdAt;
    }

    public void changeLocale(AppLocale locale) {
        this.locale = Objects.requireNonNull(locale, "locale");
        touch();
    }

    public void replaceAllergies(Collection<Allergen> allergens) {
        allergies.clear();
        allergies.addAll(allergens);
        touch();
    }

    public void replaceExcludedIngredients(Collection<UUID> ingredientIds) {
        excludedIngredientIds.clear();
        excludedIngredientIds.addAll(ingredientIds);
        touch();
    }

    public void replaceExcludedIngredientCategories(Collection<IngredientCategory> categories) {
        excludedIngredientCategories.clear();
        excludedIngredientCategories.addAll(categories);
        touch();
    }

    private void touch() {
        this.updatedAt = OffsetDateTime.now();
    }
}
