package org.smart.meal.identity.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * JWT access token settings.
 *
 * @param secret HMAC-SHA256 key, at least 32 bytes ({@code SMARTMEAL_JWT_SECRET}); when empty a random key
 *               is generated on startup and tokens become invalid after a restart (local development only)
 * @param ttl    token lifetime
 * @param issuer {@code iss} claim, checked on every request
 */
@ConfigurationProperties(prefix = "smartmeal.security.jwt")
public record JwtProperties(
        String secret,
        @DefaultValue("24h") Duration ttl,
        @DefaultValue("smartmeal") String issuer
) {
}
