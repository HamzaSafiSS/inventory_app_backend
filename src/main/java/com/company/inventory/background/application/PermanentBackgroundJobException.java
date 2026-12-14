package com.company.inventory.background.application;

/**
 * Thrown by a {@link BackgroundJobHandler} when retrying cannot succeed (for example a permanent
 * validation or configuration error). The worker marks the job failed without further retries.
 */
public class PermanentBackgroundJobException extends RuntimeException {

    public PermanentBackgroundJobException(String message) {
        super(message);
    }

    public PermanentBackgroundJobException(String message, Throwable cause) {
        super(message, cause);
    }
}
