package com.company.inventory.common.api;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Individual error entry inside {@link ApiResponse#errors()} aligned with Phase 2.5 Section 5.3.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiErrorDetail(
        String code,
        String field,
        String message
) {
    public static ApiErrorDetail field(String field, String message) {
        return new ApiErrorDetail(null, field, message);
    }

    public static ApiErrorDetail of(String code, String message) {
        return new ApiErrorDetail(code, null, message);
    }
}

