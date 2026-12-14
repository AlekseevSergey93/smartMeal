package org.smart.meal.pricing;

/** The moderation decision cannot be applied (unknown ingredient, nothing to confirm, wrong status). */
public class InvalidMatchDecisionException extends RuntimeException {

    public InvalidMatchDecisionException(String message) {
        super(message);
    }
}
