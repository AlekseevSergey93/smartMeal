package org.smart.meal.catalog.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import org.smart.meal.nutrition.NutritionFacts;

import java.math.BigDecimal;
import java.util.Optional;

/** Nutrients per 100 g of an ingredient; all null until filled from FDC or manually. */
@Embeddable
public class Nutrients100 {

    @Column(name = "kcal_100")
    private BigDecimal kcal;

    @Column(name = "protein_100")
    private BigDecimal protein;

    @Column(name = "fat_100")
    private BigDecimal fat;

    @Column(name = "carbs_100")
    private BigDecimal carbs;

    @Column(name = "fiber_100")
    private BigDecimal fiber;

    @Column(name = "sugar_100")
    private BigDecimal sugar;

    @Column(name = "salt_100")
    private BigDecimal salt;

    protected Nutrients100() {
    }

    public static Nutrients100 of(NutritionFacts facts) {
        Nutrients100 n = new Nutrients100();
        NutritionFacts rounded = facts.rounded(2);
        n.kcal = rounded.kcal();
        n.protein = rounded.protein();
        n.fat = rounded.fat();
        n.carbs = rounded.carbs();
        n.fiber = rounded.fiber();
        n.sugar = rounded.sugar();
        n.salt = facts.salt().setScale(3, java.math.RoundingMode.HALF_UP);
        return n;
    }

    public Optional<NutritionFacts> toFacts() {
        if (kcal == null) {
            return Optional.empty();
        }
        return Optional.of(new NutritionFacts(kcal, orZero(protein), orZero(fat), orZero(carbs),
                orZero(fiber), orZero(sugar), orZero(salt)));
    }

    private static BigDecimal orZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }
}
