package com.company.inventory.common.api;

import com.company.inventory.common.exception.BadRequestException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.util.Map;

/**
 * Validates and builds Spring Data {@link Pageable} instances using Phase 2.5 Section 8
 * conventions (`page`, `size`, `sort=field,asc|desc`) with explicit sort-field allowlists
 * and configurable maximum page sizes.
 */
public final class PageableFactory {

    private PageableFactory() {
    }

    public static Pageable build(
            Integer page,
            Integer size,
            String sortParam,
            int defaultSize,
            int maxSize,
            Map<String, String> allowedSortFields,
            Sort defaultSort
    ) {
        int resolvedPage = page != null ? page : 0;
        int resolvedSize = size != null ? size : defaultSize;

        if (resolvedPage < 0) {
            throw new BadRequestException("INVALID_PAGINATION", "Page index must be 0 or greater");
        }
        if (resolvedSize < 1 || resolvedSize > maxSize) {
            throw new BadRequestException(
                    "INVALID_PAGINATION",
                    "Page size must be between 1 and " + maxSize
            );
        }

        Sort resolvedSort = parseSort(sortParam, allowedSortFields, defaultSort);
        return PageRequest.of(resolvedPage, resolvedSize, resolvedSort);
    }

    private static Sort parseSort(
            String sortParam,
            Map<String, String> allowedSortFields,
            Sort defaultSort
    ) {
        if (sortParam == null || sortParam.isBlank()) {
            return defaultSort != null ? defaultSort : Sort.unsorted();
        }

        String[] parts = sortParam.split(",");
        if (parts.length > 2) {
            throw new BadRequestException(
                    "INVALID_SORT_PARAMETER",
                    "Sort parameter must follow the format 'field,asc' or 'field,desc'"
            );
        }

        String requestedField = parts[0].trim();
        String mappedProperty = allowedSortFields != null ? allowedSortFields.get(requestedField) : null;
        if (mappedProperty == null) {
            throw new BadRequestException(
                    "INVALID_SORT_FIELD",
                    "Unsupported sort field: " + requestedField
            );
        }

        Sort.Direction direction = Sort.Direction.ASC;
        if (parts.length == 2 && !parts[1].isBlank()) {
            String rawDirection = parts[1].trim().toUpperCase();
            if ("ASC".equals(rawDirection)) {
                direction = Sort.Direction.ASC;
            } else if ("DESC".equals(rawDirection)) {
                direction = Sort.Direction.DESC;
            } else {
                throw new BadRequestException(
                        "INVALID_SORT_DIRECTION",
                        "Sort direction must be 'asc' or 'desc'"
                );
            }
        }

        return Sort.by(direction, mappedProperty);
    }
}

