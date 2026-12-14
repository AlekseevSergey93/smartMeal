package org.smart.meal.identity;

import java.util.UUID;

/**
 * @param locale preferred language code ({@code en} / {@code ru})
 */
public record UserResponse(
        UUID id,
        String email,
        String locale
) {}
