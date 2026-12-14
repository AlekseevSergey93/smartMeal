package org.smart.meal.shopping.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Total amount of one ingredient in the list. {@code ingredientId} is {@code null} for a line not matched
 * with a canonical ingredient ({@code name} is then its source name). Staples are not included by default.
 */
@Getter
@Entity
@Table(name = "shopping_item")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ShoppingItem {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "list_id", nullable = false, updatable = false)
    private ShoppingList list;

    @Column(name = "ingredient_id", updatable = false)
    private UUID ingredientId;

    @Column(nullable = false, updatable = false)
    private String name;

    @Column(name = "total_grams", updatable = false)
    private BigDecimal totalGrams;

    @Column(name = "amount_incomplete", nullable = false, updatable = false)
    private boolean amountIncomplete;

    @Column(name = "is_staple", nullable = false, updatable = false)
    private boolean staple;

    @Column(nullable = false)
    private boolean include;

    ShoppingItem(ShoppingList list, ShoppingListAggregator.AggregatedItem aggregated) {
        this.id = UUID.randomUUID();
        this.list = list;
        this.ingredientId = aggregated.ingredientId();
        this.name = aggregated.name();
        this.totalGrams = aggregated.totalGrams();
        this.amountIncomplete = aggregated.amountIncomplete();
        this.staple = aggregated.staple();
        this.include = !aggregated.staple();
    }

    public void setInclude(boolean include) {
        this.include = include;
    }
}
