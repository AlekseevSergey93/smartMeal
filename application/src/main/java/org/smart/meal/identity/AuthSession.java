package org.smart.meal.identity;

import java.time.Duration;

/**
 * Result of a sign-in or a refresh: the access token for the response body and the refresh token
 * for the HttpOnly cookie (never put into the body, ADR-8).
 */
public record AuthSession(TokenResponse accessToken, String refreshToken, Duration refreshTtl) {
}
