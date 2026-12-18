package org.smart.meal.catalog.domain;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapKeyColumn;
import jakarta.persistence.MapKeyEnumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import org.smart.meal.catalog.Allergen;
import org.smart.meal.catalog.BaseUnit;
import org.smart.meal.catalog.IngredientCategory;
import org.smart.meal.i18n.AppLocale;
import org.smart.meal.nutrition.FoodNutrients;
import org.smart.meal.nutrition.NutritionFacts;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Canonical product used in recipes (not a store item). {@code code} is immutable. */
@Getter
@Entity
@Table(name = "ingredient")
public class Ingredient {

    @Id
    private UUID id;

    @Column(nullable = false, updatable = false)
    private String code;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private IngredientCategory category;

    @Enumerated(EnumType.STRING)
    @Column(name = "base_unit", nullable = false)
    private BaseUnit baseUnit;

    @Column(name = "grams_per_piece")
    private BigDecimal gramsPerPiece;

    @Column(name = "density_g_per_ml")
    private BigDecimal densityGPerMl;

    /** Weight of one unit specific to this ingredient (garlic head, can of beans); see {@link #gramsPerUnit}. */
    @ElementCollection
    @CollectionTable(name = "ingredient_unit_weight", joinColumns = @JoinColumn(name = "ingredient_id"))
    @MapKeyColumn(name = "unit")
    @MapKeyEnumerated(EnumType.STRING)
    @Column(name = "grams", nullable = false)
    private Map<MeasureUnit, BigDecimal> unitWeights = new EnumMap<>(MeasureUnit.class);

    @Embedded
    private Nutrients100 nutrients;

    @Column(name = "fdc_id")
    private String fdcId;

    @Column(name = "fdc_query")
    private String fdcQuery;

    @Enumerated(EnumType.STRING)
    @Column(name = "nutrient_source")
    private NutrientSource nutrientSource;

    @Column(name = "is_staple", nullable = false)
    private boolean staple;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Diet diet;

    @ElementCollection
    @CollectionTable(name = "ingredient_i18n", joinColumns = @JoinColumn(name = "ingredient_id"))
    @MapKeyColumn(name = "locale")
    @Column(name = "name", nullable = false)
    private Map<String, String> names = new HashMap<>();

    @ElementCollection
    @CollectionTable(name = "ingredient_alias", joinColumns = @JoinColumn(name = "ingredient_id"))
    private Set<IngredientAlias> aliases = new HashSet<>();

    @ElementCollection
    @CollectionTable(name = "ingredient_allergen", joinColumns = @JoinColumn(name = "ingredient_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "allergen", nullable = false)
    private Set<Allergen> allergens = EnumSet.noneOf(Allergen.class);

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    protected Ingredient() {
    }

    public Ingredient(String code, IngredientCategory category, BaseUnit baseUnit) {
        this.id = UUID.randomUUID();
        this.code = code;
        this.category = category;
        this.baseUnit = baseUnit;
        this.diet = Diet.VEGAN;
        this.createdAt = OffsetDateTime.now();
        this.updatedAt = createdAt;
    }

    /** Name in the requested locale, falling back to the base locale and then to the code. */
    public String name(AppLocale locale) {
        String name = names.get(locale.code());
        if (name == null) {
            name = names.get(AppLocale.BASE.code());
        }
        return name != null ? name : code;
    }

    /** Weight of one unit defined for this ingredient, {@code null} when the general conversion applies. */
    public BigDecimal gramsPerUnit(MeasureUnit unit) {
        return unitWeights.get(unit);
    }

    public Optional<NutritionFacts> nutritionPer100g() {
        return nutrients == null ? Optional.empty() : nutrients.toFacts();
    }

    public boolean nutrientsEditableByImport() {
        return nutrientSource != NutrientSource.MANUAL;
    }

    /** Query used to find the ingredient in FoodData Central: explicit query or the EN name. */
    public String fdcSearchQuery() {
        return fdcQuery != null && !fdcQuery.isBlank() ? fdcQuery : name(AppLocale.EN);
    }

    public void applyFoodNutrients(FoodNutrients food) {
        if (!nutrientsEditableByImport()) {
            throw new IllegalStateException("Nutrients of '" + code + "' are maintained manually");
        }
        this.nutrients = Nutrients100.of(food.per100g());
        this.fdcId = food.sourceId();
        this.nutrientSource = NutrientSource.FDC;
        this.updatedAt = OffsetDateTime.now();
    }

    // test and seeding support

    public Ingredient withName(AppLocale locale, String name) {
        names.put(locale.code(), name);
        return this;
    }

    public Ingredient withAlias(AppLocale locale, String alias) {
        aliases.add(new IngredientAlias(locale.code(), alias));
        return this;
    }

    public Ingredient withPhysics(BigDecimal gramsPerPiece, BigDecimal densityGPerMl) {
        this.gramsPerPiece = gramsPerPiece;
        this.densityGPerMl = densityGPerMl;
        return this;
    }

    public Ingredient withUnitWeight(MeasureUnit unit, BigDecimal grams) {
        unitWeights.put(unit, grams);
        return this;
    }

    public Ingredient withAllergens(Set<Allergen> allergens) {
        this.allergens.clear();
        this.allergens.addAll(allergens);
        return this;
    }

    public Ingredient withFlags(boolean staple, Diet diet) {
        this.staple = staple;
        this.diet = diet;
        return this;
    }

    public Ingredient withManualNutrients(NutritionFacts per100g) {
        this.nutrients = Nutrients100.of(per100g);
        this.nutrientSource = NutrientSource.MANUAL;
        return this;
    }
}
