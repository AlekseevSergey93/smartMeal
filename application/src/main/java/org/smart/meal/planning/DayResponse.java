package org.smart.meal.planning;

import java.time.LocalDate;
import java.util.List;

public record DayResponse(int dayNo, LocalDate date, List<VariantResponse> variants) {
}
