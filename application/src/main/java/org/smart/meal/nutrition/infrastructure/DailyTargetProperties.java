package org.smart.meal.nutrition.infrastructure;

import org.smart.meal.nutrition.ActivityLevel;
import org.smart.meal.nutrition.Goal;
import org.smart.meal.nutrition.Sex;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;
import java.util.EnumMap;
import java.util.Map;

/**
 * Parameters of the daily target calculation (see docs/domain/nutrition.md). Map entries missing in
 * the configuration fall back to the defaults below, so a single value can be overridden.
 *
 * @param activityFactors BMR multiplier per activity level
 * @param goalAdjustments relative calorie adjustment per goal (-0.15 = 15% deficit)
 * @param proteinPerKg    protein norm per goal, g per kg of body weight
 * @param fatShare        share of calories from fat
 * @param minKcal         lower bound of the target per sex: a deficit never goes below it; when the
 *                        expenditure (TDEE) itself is lower, the target is not raised above TDEE
 * @param proteinReferenceBmi  BMI of the reference weight for protein ({@code bmi × height²});
 *                        above it protein is calculated from the adjusted weight
 * @param adjustedWeightFactor share of the excess over the reference weight counted for protein:
 *                        {@code adjusted = reference + factor × (weight − reference)}
 */
@ConfigurationProperties(prefix = "smartmeal.nutrition.target")
public record DailyTargetProperties(
        Map<ActivityLevel, BigDecimal> activityFactors,
        Map<Goal, BigDecimal> goalAdjustments,
        Map<Goal, BigDecimal> proteinPerKg,
        BigDecimal fatShare,
        Map<Sex, Integer> minKcal,
        BigDecimal proteinReferenceBmi,
        BigDecimal adjustedWeightFactor
) {

    private static final Map<ActivityLevel, BigDecimal> DEFAULT_ACTIVITY_FACTORS = Map.of(
            ActivityLevel.SEDENTARY, new BigDecimal("1.2"),
            ActivityLevel.LIGHT, new BigDecimal("1.375"),
            ActivityLevel.MODERATE, new BigDecimal("1.55"),
            ActivityLevel.ACTIVE, new BigDecimal("1.725"),
            ActivityLevel.VERY_ACTIVE, new BigDecimal("1.9"));

    private static final Map<Goal, BigDecimal> DEFAULT_GOAL_ADJUSTMENTS = Map.of(
            Goal.LOSE_WEIGHT, new BigDecimal("-0.15"),
            Goal.MAINTAIN, BigDecimal.ZERO,
            Goal.GAIN_MASS, new BigDecimal("0.10"));

    private static final Map<Goal, BigDecimal> DEFAULT_PROTEIN_PER_KG = Map.of(
            Goal.LOSE_WEIGHT, new BigDecimal("2.0"),
            Goal.MAINTAIN, new BigDecimal("1.6"),
            Goal.GAIN_MASS, new BigDecimal("1.8"));

    private static final BigDecimal DEFAULT_FAT_SHARE = new BigDecimal("0.25");

    private static final Map<Sex, Integer> DEFAULT_MIN_KCAL = Map.of(Sex.MALE, 1500, Sex.FEMALE, 1200);

    private static final BigDecimal DEFAULT_PROTEIN_REFERENCE_BMI = new BigDecimal("25");

    private static final BigDecimal DEFAULT_ADJUSTED_WEIGHT_FACTOR = new BigDecimal("0.4");

    public DailyTargetProperties {
        activityFactors = withDefaults(ActivityLevel.class, DEFAULT_ACTIVITY_FACTORS, activityFactors);
        goalAdjustments = withDefaults(Goal.class, DEFAULT_GOAL_ADJUSTMENTS, goalAdjustments);
        proteinPerKg = withDefaults(Goal.class, DEFAULT_PROTEIN_PER_KG, proteinPerKg);
        fatShare = fatShare == null ? DEFAULT_FAT_SHARE : fatShare;
        minKcal = withDefaults(Sex.class, DEFAULT_MIN_KCAL, minKcal);
        proteinReferenceBmi = proteinReferenceBmi == null ? DEFAULT_PROTEIN_REFERENCE_BMI : proteinReferenceBmi;
        adjustedWeightFactor = adjustedWeightFactor == null ? DEFAULT_ADJUSTED_WEIGHT_FACTOR : adjustedWeightFactor;

        if (activityFactors.values().stream().anyMatch(f -> f.signum() <= 0)) {
            throw new IllegalArgumentException("Activity factors must be positive");
        }
        if (goalAdjustments.values().stream().anyMatch(a -> a.compareTo(BigDecimal.ONE.negate()) <= 0)) {
            throw new IllegalArgumentException("Goal adjustments must be greater than -1");
        }
        if (proteinPerKg.values().stream().anyMatch(p -> p.signum() < 0)) {
            throw new IllegalArgumentException("Protein per kg must not be negative");
        }
        if (fatShare.signum() < 0 || fatShare.compareTo(BigDecimal.ONE) >= 0) {
            throw new IllegalArgumentException("Fat share must be in [0, 1)");
        }
        if (minKcal.values().stream().anyMatch(k -> k < 0)) {
            throw new IllegalArgumentException("Min kcal must not be negative");
        }
        if (proteinReferenceBmi.signum() <= 0) {
            throw new IllegalArgumentException("Protein reference BMI must be positive");
        }
        if (adjustedWeightFactor.signum() < 0 || adjustedWeightFactor.compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException("Adjusted weight factor must be in [0, 1]");
        }
    }

    /** Defaults of all parameters. */
    public static DailyTargetProperties defaults() {
        return new DailyTargetProperties(null, null, null, null, null, null, null);
    }

    private static <K extends Enum<K>, V> Map<K, V> withDefaults(
            Class<K> type, Map<K, V> defaults, Map<K, V> configured) {
        Map<K, V> result = new EnumMap<>(type);
        result.putAll(defaults);
        if (configured != null) {
            result.putAll(configured);
        }
        return Map.copyOf(result);
    }
}
