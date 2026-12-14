package org.smart.meal.planning;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record SelectVariantRequest(@NotNull @Min(1) Integer variantNo) {
}
