package com.company.inventory.common.api;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.List;

/**
 * Standard JSON response envelope for all REST API endpoints under {@code /api/v1},
 * conforming to Phase 2.5 Section 5.1–5.3.
 */
public record ApiResponse<T>(
        boolean success,
        String message,
        Instant timestamp,
        @JsonInclude(JsonInclude.Include.ALWAYS) T data,
        @JsonInclude(JsonInclude.Include.NON_NULL) List<ApiErrorDetail> errors
) {
    public static <T> ApiResponse<T> ok(T data) {
        return ok("Success", data);
    }

    public static <T> ApiResponse<T> ok(String message, T data) {
        return new ApiResponse<>(true, message, Instant.now(), data, null);
    }

    public static <T> ApiResponse<T> error(String message, List<ApiErrorDetail> errors) {
        return new ApiResponse<>(false, message, Instant.now(), null, errors);
    }

    public static <T> ApiResponse<T> error(String code, String message) {
        return error(message, List.of(ApiErrorDetail.of(code, message)));
    }

    public static <T> ApiResponse<T> degraded(String message, T data, List<ApiErrorDetail> errors) {
        return new ApiResponse<>(false, message, Instant.now(), data, errors);
    }
}
