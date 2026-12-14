package org.smart.meal.identity;

import jakarta.validation.constraints.NotBlank;

/** @param locale {@code en} / {@code ru} */
public record ChangeLocaleRequest(@NotBlank String locale) {}
