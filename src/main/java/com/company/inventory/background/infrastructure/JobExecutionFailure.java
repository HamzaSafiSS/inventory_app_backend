package com.company.inventory.background.infrastructure;

/**
 * Internal exception used to signal a failed job attempt without leaking handler stack traces into
 * persisted error text.
 */
class JobExecutionFailure extends RuntimeException {

    JobExecutionFailure(String message, Throwable cause) {
        super(message, cause);
    }
}
