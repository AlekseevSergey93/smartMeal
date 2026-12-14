package org.smart.meal.identity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import lombok.Getter;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** Weight of a user on a date (one record per day). Written by {@link WeightRecordRepository#upsert}. */
@Getter
@Entity
@Table(name = "weight_history")
@IdClass(WeightRecord.Key.class)
public class WeightRecord {

    @Id
    @Column(name = "user_id")
    private UUID userId;

    @Id
    @Column(name = "date")
    private LocalDate date;

    @Column(name = "weight_kg", nullable = false)
    private BigDecimal weightKg;

    protected WeightRecord() {
    }

    public record Key(UUID userId, LocalDate date) implements Serializable {

        @SuppressWarnings("unused") // required by JPA
        public Key() {
            this(null, null);
        }
    }
}
