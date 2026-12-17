package org.smart.meal.identity.web;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.smart.meal.identity.AuthService;
import org.smart.meal.identity.AuthSession;
import org.smart.meal.identity.InvalidRefreshTokenException;
import org.smart.meal.identity.LoginRequest;
import org.smart.meal.identity.TokenResponse;
import org.smart.meal.identity.infrastructure.RefreshTokenProperties;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseCookie;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;

/**
 * Sign-in, token refresh and sign-out (ADR-8). The access token is returned in the body; the refresh token
 * only in an {@code HttpOnly; Secure; SameSite=Strict} cookie limited to {@code /api/v1/auth}, so scripts cannot
 * read it and the browser sends it nowhere else.
 */
@RestController
@RequestMapping(AuthController.PATH)
class AuthController {

    static final String PATH = "/api/v1/auth";

    private final AuthService authService;
    private final RefreshTokenProperties refreshProperties;

    AuthController(AuthService authService, RefreshTokenProperties refreshProperties) {
        this.authService = authService;
        this.refreshProperties = refreshProperties;
    }

    @PostMapping("/login")
    TokenResponse login(@Valid @RequestBody LoginRequest request, HttpServletResponse response) {
        return withCookie(authService.login(request), response);
    }

    @PostMapping("/refresh")
    TokenResponse refresh(@CookieValue(name = "${smartmeal.security.refresh.cookie-name:smartmeal_refresh}",
                                       required = false) String refreshToken,
                          HttpServletResponse response) {
        return withCookie(authService.refresh(refreshToken), response);
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(@CookieValue(name = "${smartmeal.security.refresh.cookie-name:smartmeal_refresh}",
                             required = false) String refreshToken,
                HttpServletResponse response) {
        authService.logout(refreshToken);
        response.addHeader(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO).toString());
    }

    /** A dead cookie is removed, so the client stops sending it. */
    @ExceptionHandler(InvalidRefreshTokenException.class)
    ProblemDetail handleInvalidRefreshToken(InvalidRefreshTokenException e, HttpServletResponse response) {
        response.addHeader(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO).toString());
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, e.getMessage());
    }

    private TokenResponse withCookie(AuthSession session, HttpServletResponse response) {
        response.addHeader(HttpHeaders.SET_COOKIE, cookie(session.refreshToken(), session.refreshTtl()).toString());
        return session.accessToken();
    }

    private ResponseCookie cookie(String value, Duration maxAge) {
        return ResponseCookie.from(refreshProperties.cookieName(), value)
                .httpOnly(true)
                .secure(refreshProperties.cookieSecure())
                .sameSite("Strict")
                .path(PATH)
                .maxAge(maxAge)
                .build();
    }
}
