package com.company.inventory.common.exception;

import org.springframework.http.HttpStatus;

/**
 * Thrown when a requested domain resource cannot be found within the authorized scope.
 */
public class ResourceNotFoundException extends ApplicationException {

    public ResourceNotFoundException(String message) {
        super(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", message);
    }

    public ResourceNotFoundException(String resourceName, Object identifier) {
        super(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", resourceName + " not found: " + identifier);
    }
}

