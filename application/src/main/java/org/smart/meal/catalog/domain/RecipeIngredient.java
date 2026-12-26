package org.smart.meal.catalog.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * One ingredient line of a recipe. {@code ingredientId} is null while the line is not matched with
 * a canonical ingredient; {@code originalText} is kept so matching can be repeated.
 * {@code quantity}/{@code unit} are for the whole recipe ({@code servings} portions),
 * {@code gramsPerPortion} for one portion.
 */
@Embeddable
public class RecipeIngredient {

    @Column(name = "ingredient_id")
    private UUID ingredientId;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "quantity")
    private BigDecimal quantity;

    @Enumerated(EnumType.STRING)
    @Column(name = "unit")
    private MeasureUnit unit;

    @Column(name = "grams_per_portion")
    private BigDecimal gramsPerPortion;

    @Column(name = "edible_grams_per_portion")
    private BigDecimal edibleGramsPerPortion;

    @Column(name = "to_taste", nullable = false)
    private boolean toTaste;

    @Column(name = "original_text", nullable = false)
    private String originalText;

    protected RecipeIngredient() {
    }

    public RecipeIngredient(UUID ingredientId, String name, BigDecimal quantity, MeasureUnit unit,
                            BigDecimal gramsPerPortion, boolean toTaste, String originalText) {
        this(ingredientId, name, quantity, unit, gramsPerPortion, toTaste, originalText, null);
    }

    public RecipeIngredient(UUID ingredientId, String name, BigDecimal quantity, MeasureUnit unit,
                            BigDecimal gramsPerPortion, boolean toTaste, String originalText,
                            BigDecimal edibleGramsPerPortion) {
        this.edibleGramsPerPortion = edibleGramsPerPortion;
        this.ingredientId = ingredientId;
        this.name = name;
        this.quantity = quantity;
        this.unit = unit;
        this.gramsPerPortion = gramsPerPortion;
        this.toTaste = toTaste;
        this.originalText = originalText;
    }

    public UUID getIngredientId() {
        return ingredientId;
    }

    public String getName() {
        return name;
    }

    public BigDecimal getQuantity() {
        return quantity;
    }

    public MeasureUnit getUnit() {
        return unit;
    }

    public BigDecimal getGramsPerPortion() {
        return gramsPerPortion;
    }

    public BigDecimal nutritionGrams() {
        return edibleGramsPerPortion == null ? gramsPerPortion : edibleGramsPerPortion;
    }

    public boolean hasReviewedYield() {
        return edibleGramsPerPortion != null;
    }

    public boolean isToTaste() {
        return toTaste;
    }

    public String getOriginalText() {
        return originalText;
    }

    public boolean isMatched() {
        return ingredientId != null;
    }
}
