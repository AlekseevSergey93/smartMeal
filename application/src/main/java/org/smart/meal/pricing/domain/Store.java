package org.smart.meal.pricing.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.smart.meal.i18n.AppLocale;

import java.math.BigDecimal;
import java.util.UUID;

/** A store in Limassol, created by a database migration. */
@Getter
@Entity
@Table(name = "store")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Store {

    @Id
    private UUID id;

    @Column(nullable = false, updatable = false, length = 48)
    private String code;

    @Column(nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private StoreType type;

    /** Language of product names on the source. */
    @Column(nullable = false)
    private String locale;

    @Column(name = "base_url")
    private String baseUrl;

    @Column(name = "wolt_slug", length = 128)
    private String woltSlug;

    @Column(name = "delivery_fee")
    private BigDecimal deliveryFee;

    @Column(name = "free_delivery_from")
    private BigDecimal freeDeliveryFrom;

    @Column(name = "min_order")
    private BigDecimal minOrder;

    @Column(nullable = false)
    private boolean enabled;

    public AppLocale sourceLocale() {
        return AppLocale.fromCode(locale);
    }
}
