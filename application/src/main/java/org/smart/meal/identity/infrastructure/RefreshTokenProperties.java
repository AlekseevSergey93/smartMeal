package org.smart.meal.identity.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Refresh tokens of the web client (ADR-8).
 *
 * @param ttl           lifetime of a sign-in without activity: every refresh issues a token with a new full TTL
 * @param reuseInterval a token used again within this interval after its rotation is treated as a race of two
 *                      tabs (a sibling token is issued); later reuse means theft and revokes the whole family
 * @param cookieName    name of the HttpOnly cookie
 * @param cookieSecure  {@code Secure} attribute; disable only for local HTTP in browsers that do not treat
 *                      {@code localhost} as secure (Safari)
 */
@ConfigurationProperties(prefix = "smartmeal.security.refresh")
public record RefreshTokenProperties(
        @DefaultValue("30d") Duration ttl,
        @DefaultValue("10s") Duration reuseInterval,
        @DefaultValue("smartmeal_refresh") String cookieName,
        @DefaultValue("true") boolean cookieSecure
) {
}
