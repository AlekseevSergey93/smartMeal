package org.smart.meal.pricing.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class EffectivePriceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 14);
    private static final BigDecimal REGULAR = new BigDecimal("2.39");
    private static final BigDecimal PROMO = new BigDecimal("1.89");

    @Test
    void regularPriceWithoutPromotion() {
        assertThat(EffectivePrice.of(REGULAR, null, null, TODAY)).isEqualByComparingTo("2.39");
    }

    @Test
    void promoPriceWhileThePromotionLasts() {
        assertThat(EffectivePrice.of(REGULAR, PROMO, TODAY.plusDays(3), TODAY)).isEqualByComparingTo("1.89");
    }

    @Test
    void promoPriceOnTheLastDayOfThePromotion() {
        assertThat(EffectivePrice.of(REGULAR, PROMO, TODAY, TODAY)).isEqualByComparingTo("1.89");
    }

    @Test
    void regularPriceAfterThePromotionEnded() {
        assertThat(EffectivePrice.of(REGULAR, PROMO, TODAY.minusDays(1), TODAY)).isEqualByComparingTo("2.39");
    }

    @Test
    void promotionWithoutEndDateIsValidUntilTheNextSync() {
        // the source shows the promo now, the daily sync removes it when it disappears from the source
        assertThat(EffectivePrice.of(REGULAR, PROMO, null, TODAY)).isEqualByComparingTo("1.89");
    }

    @Test
    void promoPriceNotLowerThanRegularIsIgnored() {
        assertThat(EffectivePrice.of(REGULAR, new BigDecimal("2.50"), TODAY.plusDays(1), TODAY))
                .isEqualByComparingTo("2.39");
    }
}
