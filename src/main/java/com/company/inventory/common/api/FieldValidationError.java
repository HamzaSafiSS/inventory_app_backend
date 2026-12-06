package com.company.inventory.common.api;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Represents a validation error on a single request field.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record FieldValidationError(
        String field,
        String message
) {
}

