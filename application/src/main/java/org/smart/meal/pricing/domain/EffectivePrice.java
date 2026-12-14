package org.smart.meal.pricing.domain;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Price the buyer actually pays today (docs/domain/pricing.md, "Эффективная цена"): the promo price while
 * the promotion lasts, otherwise the regular price.
 */
public final class EffectivePrice {

    private EffectivePrice() {
    }

    /**
     * A promotion without an end date counts as running: the source shows it now and the daily sync removes it
     * when it disappears. A "promotion" not cheaper than the regular price is ignored.
     */
    public static BigDecimal of(BigDecimal regularPrice, BigDecimal promoPrice, LocalDate promoUntil, LocalDate today) {
        boolean promotionRuns = promoPrice != null
                && promoPrice.compareTo(regularPrice) < 0
                && (promoUntil == null || !promoUntil.isBefore(today));
        return promotionRuns ? promoPrice : regularPrice;
    }
}
