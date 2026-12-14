package org.smart.meal.shopping.domain;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Shopping list of one confirmed meal plan: the aggregate of its items. */
@Getter
@Entity
@Table(name = "shopping_list")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ShoppingList {

    @Id
    private UUID id;

    @Column(name = "meal_plan_id", nullable = false, updatable = false)
    private UUID mealPlanId;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "start_date", nullable = false, updatable = false)
    private LocalDate startDate;

    @Column(nullable = false, updatable = false)
    private int days;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @OneToMany(mappedBy = "list", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<ShoppingItem> items = new ArrayList<>();

    public ShoppingList(UUID mealPlanId, UUID userId, LocalDate startDate, int days,
                        List<ShoppingListAggregator.AggregatedItem> aggregated) {
        this.id = UUID.randomUUID();
        this.mealPlanId = mealPlanId;
        this.userId = userId;
        this.startDate = startDate;
        this.days = days;
        this.createdAt = OffsetDateTime.now();
        aggregated.forEach(a -> items.add(new ShoppingItem(this, a)));
    }

    public List<ShoppingItem> getItems() {
        return Collections.unmodifiableList(items);
    }

    public Optional<ShoppingItem> item(UUID itemId) {
        return items.stream().filter(i -> i.getId().equals(itemId)).findFirst();
    }
}
