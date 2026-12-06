package com.company.inventory.common.exception;

import org.springframework.http.HttpStatus;

/**
 * Thrown when a request violates an approved domain or business constraint.
 */
public class BusinessRuleException extends ApplicationException {

    private static final HttpStatus UNPROCESSABLE_STATUS = HttpStatus.valueOf(422);

    public BusinessRuleException(String errorCode, String message) {
        super(UNPROCESSABLE_STATUS, errorCode, message);
    }

    public BusinessRuleException(String message) {
        super(UNPROCESSABLE_STATUS, "BUSINESS_RULE_VIOLATION", message);
    }
}
