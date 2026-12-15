package org.smart.meal.optimization.web;

import org.springframework.security.oauth2.jwt.Jwt;

import java.util.UUID;

/** Id of the authenticated user: the {@code sub} claim of the access token. */
final class CurrentUser {

    private CurrentUser() {
    }

    static UUID id(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
