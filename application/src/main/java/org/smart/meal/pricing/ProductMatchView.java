package org.smart.meal.pricing;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A store product with its match, for moderation.
 *
 * @param ingredientCode matched (or suggested, for {@code PENDING}) ingredient, {@code null} when none
 * @param effectivePrice price today, with a running promotion
 */
public record ProductMatchView(
        UUID id,
        String storeCode,
        String externalId,
        String nameOriginal,
        String nameEn,
        String brand,
        String category,
        String url,
        BigDecimal packQty,
        String packUnit,
        BigDecimal regularPrice,
        BigDecimal promoPrice,
        String promoLabel,
        LocalDate promoUntil,
        BigDecimal effectivePrice,
        String ingredientCode,
        String ingredientName,
        Long recipeCount,
        BigDecimal confidence,
        MatchStatus status
) {
}
