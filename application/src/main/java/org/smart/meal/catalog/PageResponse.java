package org.smart.meal.catalog;

import java.util.List;

/** Page of results with a stable JSON shape. */
public record PageResponse<T>(List<T> content, int page, int size, long totalElements, int totalPages) {
}
