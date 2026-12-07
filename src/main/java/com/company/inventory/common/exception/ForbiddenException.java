package com.company.inventory.common.exception;

import org.springframework.http.HttpStatus;

/**
 * Thrown when an authenticated principal lacks required role, permission, membership,
 * or location/resource scope (HTTP 403).
 */
public class ForbiddenException extends ApplicationException {

    public ForbiddenException(String errorCode, String message) {
        super(HttpStatus.FORBIDDEN, errorCode, message);
    }

    public ForbiddenException(String message) {
        super(HttpStatus.FORBIDDEN, "FORBIDDEN", message);
    }
}

