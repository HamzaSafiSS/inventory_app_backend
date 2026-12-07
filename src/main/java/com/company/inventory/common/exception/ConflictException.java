package com.company.inventory.common.exception;

import org.springframework.http.HttpStatus;

/**
 * Thrown on state conflicts such as duplicate keys, optimistic lock mismatches,
 * stock reservation contention, or conflicting idempotency keys (HTTP 409).
 */
public class ConflictException extends ApplicationException {

    public ConflictException(String errorCode, String message) {
        super(HttpStatus.CONFLICT, errorCode, message);
    }

    public ConflictException(String message) {
        super(HttpStatus.CONFLICT, "CONFLICT", message);
    }
}

