package org.smart.meal.pricing;

/** The store cannot be synchronized now: a sync is running (or has just finished), or the store is disabled. */
public class StoreSyncConflictException extends RuntimeException {

    public StoreSyncConflictException(String message) {
        super(message);
    }
}
