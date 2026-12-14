package org.smart.meal.pricing.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface ScrapeRunRepository extends JpaRepository<ScrapeRun, UUID> {
}
