package com.fitnexus.common.api;

import java.util.List;

/**
 * Standard paginated payload wrapper.
 */
public record PagedResponse<T>(
        List<T> items,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
    public static <T> PagedResponse<T> of(List<T> items, int page, int size, long totalElements) {
        int totalPages = size <= 0 ? 1 : (int) Math.ceil((double) totalElements / size);
        return new PagedResponse<>(items, page, size, totalElements, totalPages);
    }
}
