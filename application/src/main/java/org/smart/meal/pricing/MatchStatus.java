package org.smart.meal.pricing;

/**
 * State of the match of a store product with a canonical ingredient.
 * <ul>
 *     <li>{@link #AUTO} — matched automatically with confidence above the threshold;</li>
 *     <li>{@link #PENDING} — not sure (or nothing found): waits for manual moderation;</li>
 *     <li>{@link #CONFIRMED} / {@link #REJECTED} — decided by a person, never recalculated automatically.</li>
 * </ul>
 */
public enum MatchStatus {
    AUTO,
    PENDING,
    CONFIRMED,
    REJECTED;

    /** The product counts as this ingredient for prices and availability. */
    public boolean usable() {
        return this == AUTO || this == CONFIRMED;
    }

    /** Set by a person: automatic matching must not change it. */
    public boolean manual() {
        return this == CONFIRMED || this == REJECTED;
    }
}
