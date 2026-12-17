package org.smart.meal.pricing.scraper;

import org.smart.meal.pricing.domain.FailureKind;

import java.io.IOException;

/** Safe to include in scrape_run: no request headers, page tokens or response bodies. */
public final class ScraperException extends IOException {

    private final FailureKind kind;

    public ScraperException(FailureKind kind, String message) {
        super(message);
        this.kind = kind;
    }

    public FailureKind kind() {
        return kind;
    }
}
