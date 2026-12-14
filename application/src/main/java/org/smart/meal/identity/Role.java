package org.smart.meal.identity;

/** Role of a user, carried in the {@code roles} claim of the access token. */
public enum Role {
    USER,
    /** may run store syncs and moderate product matches ({@code /api/v1/admin/**}) */
    ADMIN
}
