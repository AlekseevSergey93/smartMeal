package org.smart.meal.identity;

import java.util.UUID;

public record UserResponse(
        UUID id,
        String email
) {}
