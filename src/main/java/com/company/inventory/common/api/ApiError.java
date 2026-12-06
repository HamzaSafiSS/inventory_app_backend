package com.company.inventory.common.api;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * Standard error payload returned inside {@link ApiResponse} for failed requests.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiError(
        String code,
        String message,
        int status,
        String path,
        List<FieldValidationError> fieldErrors
) {
    public static ApiError of(String code, String message, int status, String path) {
        return new ApiError(code, message, status, path, null);
    }

    public static ApiError validation(String message, int status, String path, List<FieldValidationError> fieldErrors) {
        return new ApiError("VALIDATION_ERROR", message, status, path, fieldErrors);
    }
}

