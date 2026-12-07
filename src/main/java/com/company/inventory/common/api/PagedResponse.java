package com.company.inventory.common.api;

import org.springframework.data.domain.Page;

import java.util.List;

/**
 * Standard paginated collection wrapper conforming to Phase 2.5 Section 5.2.
 */
public record PagedResponse<T>(
        List<T> items,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
    public static <T> PagedResponse<T> from(Page<T> springPage) {
        return new PagedResponse<>(
                springPage.getContent(),
                springPage.getNumber(),
                springPage.getSize(),
                springPage.getTotalElements(),
                springPage.getTotalPages()
        );
    }
}

