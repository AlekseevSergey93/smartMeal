package org.smart.meal.nutrition;

import org.junit.jupiter.api.Test;
import org.smart.meal.nutrition.infrastructure.DailyTargetProperties;

import java.math.BigDecimal;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DailyTargetCalculatorTest {

    private final DailyTargetCalculator calculator = new DailyTargetCalculator(DailyTargetProperties.defaults());

    @Test
    void basalMetabolicRateByMifflinStJeor() {
        // 10·80 + 6.25·180 − 5·30 + 5 = 1780
        assertThat(DailyTargetCalculator.basalMetabolicRate(male(Goal.MAINTAIN)))
                .isEqualByComparingTo("1780");
        // 10·60 + 6.25·165 − 5·25 − 161 = 1345.25
        assertThat(DailyTargetCalculator.basalMetabolicRate(female(Goal.MAINTAIN)))
                .isEqualByComparingTo("1345.25");
    }

    @Test
    void maintainKeepsEnergyExpenditure() {
        // TDEE = 1780 × 1.55 = 2759; fat = 2759 × 0.25 / 9; protein = 1.6 g/kg; carbs = the rest
        NutritionTarget target = calculator.calculate(male(Goal.MAINTAIN));

        assertThat(target.kcal()).isEqualTo(2759);
        assertThat(target.protein()).isEqualByComparingTo("128.0");
        assertThat(target.fat()).isEqualByComparingTo("76.6");
        assertThat(target.carbs()).isEqualByComparingTo("389.4");
    }

    @Test
    void loseWeightAppliesDeficitAndHigherProtein() {
        // TDEE = 1345.25 × 1.2 = 1614.3; × 0.85 = 1372; protein = 2.0 g/kg
        NutritionTarget target = calculator.calculate(female(Goal.LOSE_WEIGHT));

        assertThat(target.kcal()).isEqualTo(1372);
        assertThat(target.protein()).isEqualByComparingTo("120.0");
        assertThat(target.fat()).isEqualByComparingTo("38.1");
        assertThat(target.carbs()).isEqualByComparingTo("137.3");
    }

    @Test
    void gainMassAppliesSurplus() {
        // 2759 × 1.10 = 3034.9; protein = 1.8 g/kg
        NutritionTarget target = calculator.calculate(male(Goal.GAIN_MASS));

        assertThat(target.kcal()).isEqualTo(3035);
        assertThat(target.protein()).isEqualByComparingTo("144.0");
    }

    @Test
    void macrosAddUpToCalories() {
        for (Goal goal : Goal.values()) {
            NutritionTarget target = calculator.calculate(female(goal));
            assertThat(macroKcal(target)).isCloseTo(target.kcal(), org.assertj.core.data.Offset.offset(2.0));
        }
    }

    @Test
    void proteinIsCappedWhenItWouldExceedCalories() {
        DailyTargetProperties properties = new DailyTargetProperties(
                null, null, Map.of(Goal.LOSE_WEIGHT, BigDecimal.TEN), null, null, null, null);
        NutritionTarget target = new DailyTargetCalculator(properties).calculate(female(Goal.LOSE_WEIGHT));

        assertThat(target.protein()).isLessThan(new BigDecimal("600"));
        assertThat(target.carbs()).isGreaterThanOrEqualTo(BigDecimal.ZERO).isLessThan(BigDecimal.ONE);
        assertThat(macroKcal(target)).isCloseTo(target.kcal(), org.assertj.core.data.Offset.offset(2.0));
    }

    @Test
    void partialConfigurationKeepsDefaults() {
        DailyTargetProperties properties = new DailyTargetProperties(
                null, Map.of(Goal.LOSE_WEIGHT, new BigDecimal("-0.20")), null, null, null, null, null);

        assertThat(properties.goalAdjustments().get(Goal.LOSE_WEIGHT)).isEqualByComparingTo("-0.20");
        assertThat(properties.goalAdjustments().get(Goal.GAIN_MASS)).isEqualByComparingTo("0.10");
        assertThat(properties.activityFactors()).hasSize(ActivityLevel.values().length);
    }

    @Test
    void rejectsInvalidConfiguration() {
        assertThatThrownBy(() -> new DailyTargetProperties(null, null, null, BigDecimal.ONE, null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DailyTargetProperties(null, null, null, null, null, null, new BigDecimal("1.5")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DailyTargetProperties(
                Map.of(ActivityLevel.LIGHT, BigDecimal.ZERO), null, null, null, null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void deficitDoesNotGoBelowMinimumKcal() {
        // 1614.3 × 0.70 = 1130 < 1200 (female minimum)
        DailyTargetProperties properties = new DailyTargetProperties(
                null, Map.of(Goal.LOSE_WEIGHT, new BigDecimal("-0.30")), null, null, null, null, null);
        NutritionTarget target = new DailyTargetCalculator(properties).calculate(female(Goal.LOSE_WEIGHT));

        assertThat(target.kcal()).isEqualTo(1200);
    }

    @Test
    void minimumDoesNotRaiseTargetAboveExpenditure() {
        // BMR 10·45 + 6.25·150 − 5·70 − 161 = 876.5; TDEE × 1.2 = 1051.8 < 1200
        BodyProfile small = new BodyProfile(Sex.FEMALE, 70, new BigDecimal("150"), new BigDecimal("45"),
                ActivityLevel.SEDENTARY, Goal.LOSE_WEIGHT);

        assertThat(calculator.calculate(small).kcal()).isEqualTo(1052);
    }

    @Test
    void minimumCanBeConfiguredPerSex() {
        DailyTargetProperties properties = new DailyTargetProperties(
                null, null, null, null, Map.of(Sex.FEMALE, 1500), null, null);

        assertThat(properties.minKcal()).containsEntry(Sex.FEMALE, 1500).containsEntry(Sex.MALE, 1500);
        // female LOSE_WEIGHT: 1372 → raised to 1500 (TDEE 1614.3 is higher)
        assertThat(new DailyTargetCalculator(properties).calculate(female(Goal.LOSE_WEIGHT)).kcal()).isEqualTo(1500);
    }

    @Test
    void proteinIsBasedOnAdjustedWeightAboveReferenceBmi() {
        // reference = 25 × 1.8² = 81 kg; adjusted = 81 + 0.4 × (120 − 81) = 96.6 kg; × 1.6 g/kg
        BodyProfile heavy = new BodyProfile(Sex.MALE, 30, new BigDecimal("180"), new BigDecimal("120"),
                ActivityLevel.MODERATE, Goal.MAINTAIN);

        assertThat(calculator.proteinWeight(heavy)).isEqualByComparingTo("96.6");
        assertThat(calculator.calculate(heavy).protein()).isEqualByComparingTo("154.6");
    }

    @Test
    void proteinIsBasedOnBodyWeightUpToReferenceBmi() {
        // 80 kg at 180 cm: BMI 24.7
        assertThat(calculator.proteinWeight(male(Goal.MAINTAIN))).isEqualByComparingTo("80");
    }

    private static BodyProfile male(Goal goal) {
        return new BodyProfile(Sex.MALE, 30, new BigDecimal("180"), new BigDecimal("80"), ActivityLevel.MODERATE, goal);
    }

    private static BodyProfile female(Goal goal) {
        return new BodyProfile(Sex.FEMALE, 25, new BigDecimal("165"), new BigDecimal("60"), ActivityLevel.SEDENTARY, goal);
    }

    private static double macroKcal(NutritionTarget target) {
        return target.protein().doubleValue() * 4 + target.fat().doubleValue() * 9 + target.carbs().doubleValue() * 4;
    }
}
