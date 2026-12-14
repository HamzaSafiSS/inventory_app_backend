package com.company.inventory.background.application;

/**
 * SPI implemented by modules that perform asynchronous work. Executions are at-least-once, so
 * implementations must be idempotent and must not assume the job runs only once.
 */
public interface BackgroundJobHandler {

    String jobType();

    void execute(BackgroundJobContext context);

    /**
     * Invoked after a failed attempt has been persisted. {@code exhausted} is true when no retry
     * remains and the job has been marked permanently failed.
     */
    default void onAttemptFailure(BackgroundJobContext context, Throwable error, boolean exhausted) {
    }
}
