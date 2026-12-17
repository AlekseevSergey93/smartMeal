package org.smart.meal.identity;

/** The refresh token is missing, unknown, expired or revoked: the user has to sign in again (401). */
public class InvalidRefreshTokenException extends RuntimeException {

    public InvalidRefreshTokenException() {
        super("Session expired, sign in again");
    }
}
