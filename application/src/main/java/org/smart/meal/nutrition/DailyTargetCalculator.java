package org.smart.meal.nutrition;

import org.smart.meal.nutrition.infrastructure.DailyTargetProperties;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Daily nutrition target (see docs/domain/nutrition.md):
 * <ol>
 *     <li>BMR by Mifflin–St Jeor: {@code 10·weight + 6.25·height − 5·age + 5 (male) / −161 (female)};</li>
 *     <li>TDEE = BMR × activity factor;</li>
 *     <li>kcal = TDEE × (1 + goal adjustment), not below {@code min(min kcal of the sex, TDEE)};</li>
 *     <li>protein = g/kg of the goal × protein weight, fat = fat share of kcal, carbs = the rest.
 *     The protein weight is the body weight, or the adjusted weight when it exceeds the reference
 *     weight of the reference BMI: {@code reference + factor × (weight − reference)}.</li>
 * </ol>
 * Protein is capped so that protein and fat never exceed the calories: macros always add up to kcal.
 */
@Component
public class DailyTargetCalculator {

    private static final BigDecimal KCAL_PER_G_PROTEIN = BigDecimal.valueOf(4);
    private static final BigDecimal KCAL_PER_G_CARBS = BigDecimal.valueOf(4);
    private static final BigDecimal KCAL_PER_G_FAT = BigDecimal.valueOf(9);
    private static final int GRAMS_SCALE = 1;

    private final DailyTargetProperties properties;

    public DailyTargetCalculator(DailyTargetProperties properties) {
        this.properties = properties;
    }

    public NutritionTarget calculate(BodyProfile profile) {
        BigDecimal bmr = basalMetabolicRate(profile);
        BigDecimal tdee = bmr.multiply(properties.activityFactors().get(profile.activityLevel()));
        BigDecimal adjustment = BigDecimal.ONE.add(properties.goalAdjustments().get(profile.goal()));
        // a deficit never goes below the minimum, but the minimum never raises the target above TDEE
        BigDecimal floor = BigDecimal.valueOf(properties.minKcal().get(profile.sex())).min(tdee);
        int kcal = tdee.multiply(adjustment).max(floor).setScale(0, RoundingMode.HALF_UP).intValueExact();
        BigDecimal kcalValue = BigDecimal.valueOf(kcal);

        BigDecimal fat = kcalValue.multiply(properties.fatShare())
                .divide(KCAL_PER_G_FAT, GRAMS_SCALE, RoundingMode.HALF_UP);
        BigDecimal maxProtein = kcalValue.subtract(fat.multiply(KCAL_PER_G_FAT))
                .divide(KCAL_PER_G_PROTEIN, GRAMS_SCALE, RoundingMode.DOWN);
        BigDecimal protein = proteinWeight(profile).multiply(properties.proteinPerKg().get(profile.goal()))
                .setScale(GRAMS_SCALE, RoundingMode.HALF_UP)
                .min(maxProtein);
        BigDecimal carbs = kcalValue
                .subtract(protein.multiply(KCAL_PER_G_PROTEIN))
                .subtract(fat.multiply(KCAL_PER_G_FAT))
                .divide(KCAL_PER_G_CARBS, GRAMS_SCALE, RoundingMode.HALF_UP)
                .max(BigDecimal.ZERO.setScale(GRAMS_SCALE));

        return new NutritionTarget(kcal, protein, fat, carbs);
    }

    /**
     * Weight the protein norm is based on: above the reference weight (reference BMI × height²) only a
     * share of the excess counts, so excess body fat does not inflate the protein target.
     */
    BigDecimal proteinWeight(BodyProfile profile) {
        BigDecimal heightM = profile.heightCm().movePointLeft(2);
        BigDecimal reference = properties.proteinReferenceBmi().multiply(heightM).multiply(heightM);
        if (profile.weightKg().compareTo(reference) <= 0) {
            return profile.weightKg();
        }
        return reference.add(properties.adjustedWeightFactor().multiply(profile.weightKg().subtract(reference)));
    }

    /** Mifflin–St Jeor basal metabolic rate, kcal/day. */
    static BigDecimal basalMetabolicRate(BodyProfile profile) {
        BigDecimal sexConstant = profile.sex() == Sex.MALE ? BigDecimal.valueOf(5) : BigDecimal.valueOf(-161);
        return BigDecimal.TEN.multiply(profile.weightKg())
                .add(new BigDecimal("6.25").multiply(profile.heightCm()))
                .subtract(BigDecimal.valueOf(5L * profile.ageYears()))
                .add(sexConstant);
    }
}
