package org.smart.meal.identity.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public interface WeightRecordRepository extends JpaRepository<WeightRecord, WeightRecord.Key> {

    List<WeightRecord> findByUserIdOrderByDateAsc(UUID userId);

    /** Records the weight of the day; a repeated call on the same day overwrites it (race-free). */
    @Modifying
    @Query(value = """
            INSERT INTO weight_history (user_id, date, weight_kg) VALUES (:userId, :date, :weightKg)
            ON CONFLICT (user_id, date) DO UPDATE SET weight_kg = EXCLUDED.weight_kg
            """, nativeQuery = true)
    void upsert(UUID userId, LocalDate date, BigDecimal weightKg);
}
