package com.company.inventory.common.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.slf4j.MDC;

import java.time.Instant;

/**
 * Consistent JSON envelope for all REST API responses under /api/v1.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiResponse<T>(
        boolean success,
        String message,
        T data,
        ApiError error,
        Instant timestamp,
        String correlationId
) {
    public static final String CORRELATION_ID_MDC_KEY = "correlationId";

    public static <T> ApiResponse<T> ok(T data) {
        return ok("Success", data);
    }

    public static <T> ApiResponse<T> ok(String message, T data) {
        return new ApiResponse<>(true, message, data, null, Instant.now(), MDC.get(CORRELATION_ID_MDC_KEY));
    }

    public static <T> ApiResponse<T> error(ApiError error) {
        return new ApiResponse<>(false, error.message(), null, error, Instant.now(), MDC.get(CORRELATION_ID_MDC_KEY));
    }
}

