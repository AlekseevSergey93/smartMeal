package org.smart.meal.catalog.domain;

import jakarta.persistence.CascadeType;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapKeyColumn;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import lombok.Getter;
import org.smart.meal.catalog.Allergen;
import org.smart.meal.catalog.Cuisine;
import org.smart.meal.catalog.Difficulty;
import org.smart.meal.catalog.Equipment;
import org.smart.meal.catalog.MealCategory;
import org.smart.meal.catalog.RecipeSource;
import org.smart.meal.catalog.RecipeStatus;
import org.smart.meal.catalog.Tag;
import org.smart.meal.i18n.AppLocale;
import org.smart.meal.nutrition.NutritionFacts;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Recipe aggregate: localized texts, ingredient lines, steps, tags, equipment and denormalized
 * nutrition per portion. Ingredients are referenced by id (separate aggregate).
 */
@Getter
@Entity
@Table(name = "recipe")
public class Recipe {

    @Id
    private UUID id;

    @Column(nullable = false, updatable = false)
    private String code;

    @Enumerated(EnumType.STRING)
    @Column(name = "cuisine_code")
    private Cuisine cuisine;

    @Enumerated(EnumType.STRING)
    @Column(name = "meal_category")
    private MealCategory mealCategory;

    @Column(nullable = false)
    private int servings;

    @Column(name = "cook_time_min")
    private Integer cookTimeMin;

    @Enumerated(EnumType.STRING)
    private Difficulty difficulty;

    @Column(name = "image_path")
    private String imagePath;

    @Column(name = "source_image_url")
    private String sourceImageUrl;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private RecipeSource source;

    @Column(name = "source_url", nullable = false, updatable = false)
    private String sourceUrl;

    @Column(name = "source_locale", nullable = false, updatable = false)
    private String sourceLocale;

    @Column(name = "source_keywords")
    private String sourceKeywords;

    @Column(name = "source_kcal")
    private BigDecimal sourceKcal;

    /** A complete FDC calculation replaced the normal dictionary calculation for this portion. */
    @Column(name = "usda_recalculated", nullable = false)
    private boolean usdaRecalculated;

    @Column(name = "kcal_portion")
    private BigDecimal kcalPortion;

    @Column(name = "protein_portion")
    private BigDecimal proteinPortion;

    @Column(name = "fat_portion")
    private BigDecimal fatPortion;

    @Column(name = "carbs_portion")
    private BigDecimal carbsPortion;

    @Column(name = "fiber_portion")
    private BigDecimal fiberPortion;

    @Column(name = "availability_score")
    private BigDecimal availabilityScore;

    @Column(name = "duplicate_of")
    private UUID duplicateOf;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private RecipeStatus status;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @ElementCollection
    @CollectionTable(name = "recipe_i18n", joinColumns = @JoinColumn(name = "recipe_id"))
    @MapKeyColumn(name = "locale")
    private Map<String, RecipeText> texts = new HashMap<>();

    @ElementCollection
    @CollectionTable(name = "recipe_ingredient", joinColumns = @JoinColumn(name = "recipe_id"))
    @OrderColumn(name = "position")
    private List<RecipeIngredient> ingredients = new ArrayList<>();

    @OneToMany(mappedBy = "recipe", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("number")
    private List<RecipeStep> steps = new ArrayList<>();

    @ElementCollection
    @CollectionTable(name = "recipe_tag", joinColumns = @JoinColumn(name = "recipe_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "tag_code", nullable = false)
    private Set<Tag> tags = EnumSet.noneOf(Tag.class);

    @ElementCollection
    @CollectionTable(name = "recipe_equipment", joinColumns = @JoinColumn(name = "recipe_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "equipment_code", nullable = false)
    private Set<Equipment> equipment = EnumSet.noneOf(Equipment.class);

    @ElementCollection
    @CollectionTable(name = "recipe_allergen", joinColumns = @JoinColumn(name = "recipe_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "allergen", nullable = false)
    private Set<Allergen> allergens = EnumSet.noneOf(Allergen.class);

    protected Recipe() {
    }

    public static Recipe imported(String code, RecipeSource source, String sourceUrl, AppLocale sourceLocale) {
        Recipe recipe = new Recipe();
        recipe.id = UUID.randomUUID();
        recipe.code = code;
        recipe.source = source;
        recipe.sourceUrl = sourceUrl;
        recipe.sourceLocale = sourceLocale.code();
        recipe.status = RecipeStatus.IMPORTED;
        recipe.createdAt = OffsetDateTime.now();
        recipe.updatedAt = recipe.createdAt;
        return recipe;
    }

    public AppLocale sourceLocale() {
        return AppLocale.fromCode(sourceLocale);
    }

    /** Applies (re-)imported content. Translations of changed source texts are dropped as stale. */
    public void applyContent(RecipeContent content) {
        AppLocale locale = sourceLocale();
        RecipeText current = texts.get(locale.code());
        if (current == null || !content.title().equals(current.getTitle())
                || !java.util.Objects.equals(content.description(), current.getDescription())) {
            texts.clear();
            texts.put(locale.code(), new RecipeText(content.title(), content.description()));
        }
        this.servings = content.servings();
        this.cookTimeMin = content.cookTimeMin();
        this.difficulty = content.difficulty();
        this.cuisine = content.cuisine();
        this.mealCategory = content.mealCategory();
        if (content.sourceImageUrl() == null || !content.sourceImageUrl().equals(sourceImageUrl)) {
            this.imagePath = null;
        }
        this.sourceImageUrl = content.sourceImageUrl();
        this.sourceKcal = content.sourceKcal();
        this.sourceKeywords = content.sourceKeywords();
        replaceIngredients(content.ingredients());
        replaceSteps(content.steps());
        this.equipment.clear();
        this.equipment.addAll(content.equipment());
        touch();
    }

    public void replaceIngredients(List<RecipeIngredient> newIngredients) {
        ingredients.clear();
        ingredients.addAll(newIngredients);
        touch();
    }

    /**
     * Updates steps in place by number: replacing the collection would make Hibernate insert new rows
     * before deleting old ones and violate the (recipe_id, number) unique constraint.
     */
    private void replaceSteps(List<RecipeContent.StepContent> newSteps) {
        AppLocale locale = sourceLocale();
        for (int i = 0; i < newSteps.size(); i++) {
            RecipeContent.StepContent content = newSteps.get(i);
            RecipeStep step;
            if (i < steps.size()) {
                step = steps.get(i);
            } else {
                step = new RecipeStep(this, i + 1);
                steps.add(step);
            }
            step.update(locale, content.text(), content.durationMin(), content.imageUrl());
        }
        while (steps.size() > newSteps.size()) {
            steps.remove(steps.size() - 1);
        }
    }

    /**
     * Stores calculated data. Status is not changed for {@link RecipeStatus#HIDDEN} recipes.
     *
     * @param portion nutrition per portion, {@code null} when it cannot be calculated
     */
    public void applyCalculation(NutritionFacts portion, boolean usdaRecalculated, Set<Tag> tags,
                                 Set<Allergen> allergens, RecipeStatus status) {
        this.usdaRecalculated = usdaRecalculated;
        if (portion == null) {
            kcalPortion = proteinPortion = fatPortion = carbsPortion = fiberPortion = null;
        } else {
            NutritionFacts rounded = portion.rounded(2);
            kcalPortion = rounded.kcal();
            proteinPortion = rounded.protein();
            fatPortion = rounded.fat();
            carbsPortion = rounded.carbs();
            fiberPortion = rounded.fiber();
        }
        this.tags.clear();
        this.tags.addAll(tags);
        this.allergens.clear();
        this.allergens.addAll(allergens);
        if (this.status != RecipeStatus.HIDDEN) {
            this.status = status;
        }
        touch();
    }

    public Optional<NutritionFacts> portionNutrition() {
        if (kcalPortion == null) {
            return Optional.empty();
        }
        return Optional.of(new NutritionFacts(kcalPortion, proteinPortion, fatPortion, carbsPortion,
                fiberPortion, BigDecimal.ZERO, BigDecimal.ZERO));
    }

    public void markDuplicateOf(UUID canonicalId) {
        if (id.equals(canonicalId)) {
            throw new IllegalArgumentException("Recipe cannot be a duplicate of itself");
        }
        this.duplicateOf = canonicalId;
        touch();
    }

    public Optional<RecipeText> text(AppLocale locale) {
        return Optional.ofNullable(texts.get(locale.code()));
    }

    /** Locale of the text to show for the requested locale: requested, then base, then source. */
    public AppLocale displayLocale(AppLocale requested) {
        if (texts.containsKey(requested.code())) {
            return requested;
        }
        if (texts.containsKey(AppLocale.BASE.code())) {
            return AppLocale.BASE;
        }
        return sourceLocale();
    }

    public void putTranslation(AppLocale locale, String title, String description) {
        texts.put(locale.code(), new RecipeText(title, description));
        touch();
    }

    public void setImagePath(String imagePath) {
        this.imagePath = imagePath;
        touch();
    }

    public void setStatus(RecipeStatus status) {
        this.status = status;
        touch();
    }

    /** Grams per portion for an amount given for the whole recipe. */
    public BigDecimal perPortion(BigDecimal totalAmount) {
        return totalAmount.divide(BigDecimal.valueOf(servings), 2, RoundingMode.HALF_UP);
    }

    private void touch() {
        this.updatedAt = OffsetDateTime.now();
    }
}
