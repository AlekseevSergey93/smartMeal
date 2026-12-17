package org.smart.meal.catalog.importer;

import java.io.IOException;
import java.net.URI;

/** Must propagate past per-resource error handling to stop the whole source. */
final class SourceStoppedException extends IOException {
    private final int status;

    SourceStoppedException(URI uri, int status) {
        super("HTTP " + status + " at " + uri.getHost() + uri.getPath());
        this.status = status;
    }

    int status() {
        return status;
    }
}
