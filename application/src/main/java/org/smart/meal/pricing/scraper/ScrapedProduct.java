package org.smart.meal.pricing.scraper;

import org.smart.meal.pricing.domain.Pack;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/**
 * A product as found on the source.
 *
 * @param externalId   ID / SKU of the product on the source, stable between runs
 * @param brand        brand, when the source gives it separately ({@code null} otherwise); used by matching
 * @param category     department of the source, e.g. "Drinks / WINE" ({@code null} when unknown)
 * @param pack         pack size, {@code null} when unknown
 * @param promoPrice   price during a promotion, {@code null} without a promotion
 * @param promoUntil   last day of the promotion, {@code null} when the source does not say
 */
public record ScrapedProduct(
        String externalId,
        String name,
        String brand,
        String category,
        String url,
        Pack pack,
        BigDecimal regularPrice,
        BigDecimal promoPrice,
        String promoLabel,
        LocalDate promoUntil,
        boolean available
) {

    public ScrapedProduct(String externalId, String name, String brand, String category, String url, Pack pack,
                          BigDecimal regularPrice, BigDecimal promoPrice, String promoLabel, LocalDate promoUntil) {
        this(externalId, name, brand, category, url, pack, regularPrice, promoPrice, promoLabel, promoUntil, true);
    }

    public ScrapedProduct {
        Objects.requireNonNull(externalId, "externalId");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(regularPrice, "regularPrice");
    }
}
