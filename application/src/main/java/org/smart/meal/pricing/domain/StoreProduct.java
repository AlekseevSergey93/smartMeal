package org.smart.meal.pricing.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.smart.meal.pricing.MatchStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * A product of a store. Rows are inserted and their prices updated by the set-based synchronization
 * (SQL, ADR-5); the entity is used to read products and to change their match with an ingredient.
 */
@Getter
@Entity
@Table(name = "store_product")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class StoreProduct {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "store_id", nullable = false, updatable = false)
    private Store store;

    @Column(name = "external_id", nullable = false, updatable = false)
    private String externalId;

    @Column(name = "name_original", nullable = false)
    private String nameOriginal;

    @Column(name = "name_en")
    private String nameEn;

    private String brand;

    private String category;

    private String url;

    @Column(name = "pack_qty")
    private BigDecimal packQty;

    @Enumerated(EnumType.STRING)
    @Column(name = "pack_unit")
    private PackUnit packUnit;

    @Column(name = "regular_price", nullable = false)
    private BigDecimal regularPrice;

    @Column(name = "promo_price")
    private BigDecimal promoPrice;

    @Column(name = "promo_label")
    private String promoLabel;

    @Column(name = "promo_until")
    private LocalDate promoUntil;

    @Column(name = "ingredient_id")
    private UUID ingredientId;

    @Column(name = "match_confidence")
    private BigDecimal matchConfidence;

    @Enumerated(EnumType.STRING)
    @Column(name = "match_status")
    private MatchStatus matchStatus;

    @Column(nullable = false)
    private boolean available = true;

    @Column(name = "is_deleted", nullable = false)
    private boolean deleted;

    @Column(name = "first_seen_at", nullable = false)
    private OffsetDateTime firstSeenAt;

    @Column(name = "last_seen_at", nullable = false)
    private OffsetDateTime lastSeenAt;

    public Optional<Pack> pack() {
        return packQty == null || packUnit == null ? Optional.empty() : Optional.of(new Pack(packQty, packUnit));
    }

    public BigDecimal effectivePrice(LocalDate today) {
        return EffectivePrice.of(regularPrice, promoPrice, promoUntil, today);
    }

    /** Manual decision: the product is this ingredient. */
    public void confirm(UUID ingredientId) {
        this.ingredientId = Objects.requireNonNull(ingredientId, "ingredientId");
        this.matchStatus = MatchStatus.CONFIRMED;
        this.matchConfidence = BigDecimal.ONE;
    }

    /** Manual decision: the product matches no ingredient. */
    public void reject() {
        this.ingredientId = null;
        this.matchStatus = MatchStatus.REJECTED;
        this.matchConfidence = null;
    }
}
