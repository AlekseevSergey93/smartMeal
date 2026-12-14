package org.smart.meal.identity;

import java.math.BigDecimal;
import java.time.LocalDate;

public record WeightEntry(LocalDate date, BigDecimal weightKg) {}
