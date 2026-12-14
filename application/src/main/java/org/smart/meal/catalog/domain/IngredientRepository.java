package org.smart.meal.catalog.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface IngredientRepository extends JpaRepository<Ingredient, UUID> {

    Optional<Ingredient> findByCode(String code);

    /** Ingredients whose nutrients should be fetched from FDC. */
    @Query("""
            select i from Ingredient i
            where i.nutrients.kcal is null
              and (i.nutrientSource is null or i.nutrientSource <> org.smart.meal.catalog.domain.NutrientSource.MANUAL)
            order by i.code
            """)
    List<Ingredient> findWithoutNutrients();
}
