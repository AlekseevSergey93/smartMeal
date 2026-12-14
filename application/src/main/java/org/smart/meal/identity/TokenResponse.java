package org.smart.meal.identity;

/**
 * @param accessToken      JWT to send as {@code Authorization: Bearer <token>}
 * @param expiresInSeconds token lifetime
 */
public record TokenResponse(
        String accessToken,
        String tokenType,
        long expiresInSeconds
) {}
