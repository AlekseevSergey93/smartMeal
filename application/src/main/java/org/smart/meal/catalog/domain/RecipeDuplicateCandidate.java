package org.smart.meal.catalog.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.UUID;

/** Borderline duplicate pair waiting for manual review. Stored once per pair with recipeId &lt; candidateId. */
@Getter
@Entity
@Table(name = "recipe_duplicate_candidate")
public class RecipeDuplicateCandidate {

    @Id
    private UUID id;

    @Column(name = "recipe_id", nullable = false)
    private UUID recipeId;

    @Column(name = "candidate_id", nullable = false)
    private UUID candidateId;

    @Column(name = "title_similarity", nullable = false)
    private BigDecimal titleSimilarity;

    @Column(name = "ingredient_similarity", nullable = false)
    private BigDecimal ingredientSimilarity;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    protected RecipeDuplicateCandidate() {
    }

    public RecipeDuplicateCandidate(UUID first, UUID second, double titleSimilarity, double ingredientSimilarity) {
        this.id = UUID.randomUUID();
        // PostgreSQL compares UUID bytes unsigned. UUID.compareTo compares two signed longs.
        int high = Long.compareUnsigned(first.getMostSignificantBits(), second.getMostSignificantBits());
        boolean ordered = high < 0 || (high == 0
                && Long.compareUnsigned(first.getLeastSignificantBits(), second.getLeastSignificantBits()) < 0);
        this.recipeId = ordered ? first : second;
        this.candidateId = ordered ? second : first;
        this.titleSimilarity = BigDecimal.valueOf(titleSimilarity).setScale(3, RoundingMode.HALF_UP);
        this.ingredientSimilarity = BigDecimal.valueOf(ingredientSimilarity).setScale(3, RoundingMode.HALF_UP);
        this.createdAt = OffsetDateTime.now();
    }
}
