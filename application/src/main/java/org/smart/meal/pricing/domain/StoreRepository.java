package org.smart.meal.pricing.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface StoreRepository extends JpaRepository<Store, UUID> {

    Optional<Store> findByCode(String code);

    List<Store> findAllByWoltSlugIsNotNull();

    List<Store> findAllByEnabledTrueOrderByCode();
}
