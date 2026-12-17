package org.smart.meal.pricing.domain;

/** Store failures are local unless the Wolt source also has a cooldown or an access block. */
public enum FailureKind {
    NETWORK, SERVER, RATE_LIMIT, INTERRUPTED,
    ACCESS_DENIED, NOT_FOUND, HTTP, PARSE, VALIDATION, SANITY, DATABASE;

    public boolean retryable() {
        return this == NETWORK || this == SERVER || this == RATE_LIMIT || this == INTERRUPTED;
    }
}
