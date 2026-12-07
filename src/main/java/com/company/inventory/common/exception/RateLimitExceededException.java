package com.company.inventory.common.exception;

import org.springframework.http.HttpStatus;

/**
 * Thrown when a caller exceeds configured rate limits (HTTP 429).
 */
public class RateLimitExceededException extends ApplicationException {

    public RateLimitExceededException(String message) {
        super(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMIT_EXCEEDED", message);
    }
}

