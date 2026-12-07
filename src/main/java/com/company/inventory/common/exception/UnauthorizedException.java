package com.company.inventory.common.exception;

import org.springframework.http.HttpStatus;

/**
 * Thrown when authentication fails or credentials/tokens are invalid, expired, or revoked (HTTP 401).
 */
public class UnauthorizedException extends ApplicationException {

    public UnauthorizedException(String errorCode, String message) {
        super(HttpStatus.UNAUTHORIZED, errorCode, message);
    }

    public UnauthorizedException(String message) {
        super(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", message);
    }
}

